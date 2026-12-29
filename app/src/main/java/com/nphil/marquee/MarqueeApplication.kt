package com.nphil.marquee

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.nphil.marquee.backup.AndroidBackupStore
import com.nphil.marquee.backup.BackupCenter
import com.nphil.marquee.bigscreen.GlassesCenter
import com.nphil.marquee.browse.BrowseEnvironment
import com.nphil.marquee.browse.SessionBrowseSource
import com.nphil.marquee.browse.Snapshots
import com.nphil.marquee.cast.Casting
import com.nphil.marquee.core.ArrKind
import com.nphil.marquee.core.ClientIdentity
import com.nphil.marquee.core.LibraryChanges
import com.nphil.marquee.core.MarqueeCore
import com.nphil.marquee.core.NativeCore
import com.nphil.marquee.core.NativeTransport
import com.nphil.marquee.data.AppSettings
import com.nphil.marquee.data.ArrServices
import com.nphil.marquee.data.HomeLabberStore
import com.nphil.marquee.data.MRayStore
import com.nphil.marquee.data.MdbListStore
import com.nphil.marquee.data.NzbGetStore
import com.nphil.marquee.data.SecretStore
import com.nphil.marquee.data.SubtitleServices
import com.nphil.marquee.data.SubtitleStyles
import com.nphil.marquee.data.YatteeStore
import com.nphil.marquee.diagnostics.Diag
import com.nphil.marquee.diagnostics.DiagRequestLog
import com.nphil.marquee.discover.Discover
import com.nphil.marquee.discover.DiscoverFeedback
import com.nphil.marquee.discover.RequestWatch
import com.nphil.marquee.discover.ScoreShelf
import com.nphil.marquee.downloads.Downloads
import com.nphil.marquee.link.LinkedPhones
import com.nphil.marquee.live.LiveTv
import com.nphil.marquee.playback.PlaybackCoordinator
import com.nphil.marquee.playback.Trailers
import com.nphil.marquee.seerr.Seerr
import com.nphil.marquee.session.AppSession
import com.nphil.marquee.session.watchNetworkChanges
import com.nphil.marquee.tvremote.TvRemote
import com.nphil.marquee.ui.components.ToastCenter
import com.nphil.marquee.ui.detail.MediaDeletions
import com.nphil.marquee.ui.theme.ThemeCatalog
import com.nphil.marquee.ui.theme.Themes
import com.nphil.marquee.ui.theme.lucentTypography
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/**
 * The app's single instances, wired by hand: there is one of each. Only the HTTP client can be handed in, which the
 * build the baseline profile is recorded against uses to answer from fixtures.
 */
class AppContainer(
	context: Context,
	val http: OkHttpClient = OkHttpClient.Builder().addInterceptor(DiagRequestLog()).build(),
) {
	val scope: CoroutineScope = MainScope()
	val settings = AppSettings(context)
	private val identityOnce = scope.async(start = CoroutineStart.LAZY) { identity(context) }
	val core = MarqueeCore { identityOnce.await() }
	val session = AppSession(core, SecretStore(context), settings, scope)

	/** Requests: off until Settings › Integrations › Seerr turns it on. Its own secrets survive a Plex sign-out. */
	val seerr = Seerr(core, settings, SecretStore(context, "seerr"), session, scope)
	internal val subtitleServices = SubtitleServices(settings, SecretStore(context, "subtitle_services"), scope)
	internal val subtitleStyles = SubtitleStyles(settings, core, scope)
	internal val homeLabber = HomeLabberStore(SecretStore(context, "homelabber"), scope)

	/** M-Ray, who is on screen while a title is paused: off until Settings › Integrations › M-Ray turns it on. */
	internal val mray = MRayStore(core, settings, SecretStore(context, "mray"), context.noBackupFilesDir.resolve("mray-read.json"), scope)

	/** YouTube trailers from the Yattee server: off until Settings › Integrations › YouTube Trailers turns them on. */
	internal val yattee = YatteeStore(core, settings, SecretStore(context, "yattee"), scope)

	/** Download speeds from NZBGet: off until Settings › Integrations › NZBGet turns them on. */
	internal val nzbget = NzbGetStore(settings, SecretStore(context, "nzbget"), scope)

	/** Scores from MDBList: off until Settings › Integrations › MDBList turns them on. */
	internal val mdblist = MdbListStore(
		core, settings, SecretStore(context, "mdblist"), context.cacheDir.resolve("mdblist.json"), scope,
	)

	/** Which trailer a title page plays, and the mute choice every page shares. */
	internal val trailers = Trailers(this, context.applicationContext)
	internal val arrServices = ArrServices(SecretStore(context, "arr_services"), scope)

	/** Finding titles in the library and through Seerr, with whichever services are switched on. */
	internal val discover = Discover(core, session, seerr, mdblist, nzbget, arrServices)

	/** The scores under Discover's posters. */
	internal val scores = ScoreShelf(
		scope, batch = { if (discover.scoresTogether()) SCORES_TOGETHER else SCORES_ALONE }, read = discover::scores,
	)

	/** What the profile marked in Discover: not of interest, or watched elsewhere. */
	val feedback = DiscoverFeedback(settings, session.state.map { it.user?.uuid }.stateIn(scope, SharingStarted.Eagerly, null), scope)

	/** Where requests stand, for every page that shows one. */
	internal val requestWatch = RequestWatch(discover::status)
	internal val tvRemote by lazy { TvRemote(context.applicationContext, scope) }

	/** Settings › Backup & Sync: one encrypted file of the settings, saved by hand or kept up to date in a folder. */
	internal val backup = BackupCenter(
		context.applicationContext, core, session,
		AndroidBackupStore(settings.store, Diag.settings.store, context.getSharedPreferences("tv_remote", Context.MODE_PRIVATE), context.applicationContext),
		changes = {
			merge(
				settings.store.data, Diag.settings.store.data, homeLabber.link, mray.link, yattee.link, nzbget.link, mdblist.key, subtitleServices.bazarr, seerr.config,
				arrServices.saved(ArrKind.Radarr), arrServices.saved(ArrKind.Sonarr),
			)
		},
		scope,
	)

	/** The big-screen plugin: off until Settings turns it on; it watches displays only while it is on and the app is open. */
	internal val glasses by lazy { GlassesCenter(this, scope) }

	/** Linked phones: off until Settings › Linked Phones turns it on; each is the other's remote. */
	internal val link by lazy { LinkedPhones(context.applicationContext, scope) { session.state.value.user?.title } }

	internal val cast = Casting(context, settings, scope)

	/** What this app changed on the server, so every screen showing a changed title refreshes it. */
	val changes = LibraryChanges()
	val toasts = ToastCenter(scope)
	internal val downloads = Downloads(context, core, session, changes, toasts, scope, http, homeLabber)

	/** A title's delete and the steps after it, which finish after the page that started it has closed. */
	internal val deletions = MediaDeletions(core, session, changes, toasts, seerr, arrServices, scope)

	/** What Home, Library, Search and the Watchlist share: the server and profile browsed, their preferences and saved answers. */
	val browse = BrowseEnvironment(
		SessionBrowseSource(session, core, scope), settings, changes, toasts, Snapshots.directory(context.cacheDir), scope,
	)
	internal val recordingAlerts = com.nphil.marquee.live.RecordingAlerts(context.applicationContext)
	internal val live = LiveTv(this, context.cacheDir.resolve("live-tv"))

	/** What the trailer, the theme tune and the extras viewer tell each other (who is sounding, whether a player is open). */
	val playback = PlaybackCoordinator()
	val themes by lazy {
		Themes(context, ThemeCatalog.parse(context.assets.open("themes.json").use { it.readBytes().decodeToString() }))
	}
	val typography by lazy { lucentTypography(context.assets) }

	init {
		NativeCore.install(NativeTransport(http))
		scope.launch { session.restore() }
		backup.start()
		watchNetworkChanges(context.applicationContext, scope, session)
		scope.launch { session.state.map { it.user?.title }.distinctUntilChanged().collect { Diag.profile(it) } }
		scope.launch { session.state.map { it.user?.uuid }.distinctUntilChanged().collect { requestWatch.forget() } }
		scope.launch { mdblist.enabled.drop(1).collect { scores.forget() } }
		scope.launch { Snapshots.forgetWhenLeft(session, core, browse.snapshots) }
	}

	/** What this tablet tells Plex about itself, made once. */
	suspend fun clientIdentity(): ClientIdentity = identityOnce.await()

	/** What Plex shows for this tablet in its device list. */
	private suspend fun identity(context: Context) = ClientIdentity(
		clientIdentifier = settings.clientIdentifier(),
		product = "Marquee",
		version = BuildConfig.VERSION_NAME,
		platform = "Android",
		platformVersion = Build.VERSION.RELEASE,
		device = Build.MODEL,
		deviceName = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL,
	)

	private companion object {
		const val SCORES_TOGETHER = 50

		/** Without MDBList each title is a request of its own to Seerr. */
		const val SCORES_ALONE = 8
	}
}

open class MarqueeApplication : Application(), SingletonImageLoader.Factory {
	lateinit var container: AppContainer
		private set

	override fun onCreate() {
		super.onCreate()
		Diag.install(this)
		container = createContainer()
	}

	/** The one place a build other than the shipped one changes how the app is wired; see src/nonMinifiedRelease. */
	protected open fun createContainer() = AppContainer(this)

	/**
	 * Profile pictures and Plex artwork come over the app's own client. Artwork is resized by the server to the
	 * pixels a view needs, so 256 MB on disk holds several thousand posters, and a restart or a dropped
	 * connection still shows them.
	 */
	override fun newImageLoader(context: PlatformContext): ImageLoader =
		ImageLoader.Builder(context)
			.components { add(OkHttpNetworkFetcherFactory(callFactory = { container.http })) }
			.diskCache {
				DiskCache.Builder()
					.directory(context.cacheDir.resolve("art").toOkioPath())
					.maxSizeBytes(256L * 1024 * 1024)
					.build()
			}
			.build()
}

val Context.container: AppContainer get() = (applicationContext as MarqueeApplication).container
