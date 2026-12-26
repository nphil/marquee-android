package com.nphil.marquee.backup

import android.content.ContentResolver
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import java.io.FileNotFoundException

/** What an automatic backup finds in the folder before it writes. */
internal object BackupFolderRule {
	const val CURRENT = "Marquee Automatic Backup.marqueebackup"
	const val PREVIOUS = "Marquee Automatic Backup (previous).marqueebackup"

	/** What the two were called up to 0.20.0. The first is still read; both go once a backup is saved under the new names. */
	const val OLD_CURRENT = "Marquee.marqueebackup"
	const val OLD_PREVIOUS = "Marquee (previous).marqueebackup"

	/** The backup already in the folder: when it was made, and whether it is this account's. */
	class Existing(val createdAt: Long, val belongs: Boolean)

	sealed interface Verdict {
		data object Write : Verdict

		/** The folder holds another Plex account's backup, which is never replaced. */
		data object OtherAccount : Verdict

		/** The folder holds a backup newer than anything this device saved or restored. */
		data class Newer(val createdAt: Long) : Verdict
	}

	fun verdict(existing: Existing?, knownNewest: Long, replacingNewer: Boolean): Verdict = when {
		existing == null -> Verdict.Write
		!existing.belongs -> Verdict.OtherAccount
		existing.createdAt > knownNewest && !replacingNewer -> Verdict.Newer(existing.createdAt)
		else -> Verdict.Write
	}

	/**
	 * Where a folder is, for the page: "This device › Documents › Marquee", or "Drive › Backups" where only the folder's
	 * own [name] is known. [documentId] is a path on the device's storage alone; every other provider's is its own secret.
	 */
	fun place(authority: String?, documentId: String, name: String?, provider: String?): String? {
		if (authority != DEVICE_STORAGE) return listOfNotNull(provider, name).ifEmpty { return null }.joinToString(" › ")
		val volume = if (documentId.substringBefore(':') == "primary") "This device" else "Storage card"
		return (listOf(volume) + documentId.substringAfter(':', "").split('/').filter { it.isNotEmpty() }).joinToString(" › ")
	}

	const val DEVICE_STORAGE = "com.android.externalstorage.documents"
}

/** A folder the person chose with the system's picker, reached through the storage framework so Drive and network providers work. */
internal class BackupFolder(private val resolver: ContentResolver) {
	/** The backup file in [tree], or null when there is none. */
	fun read(tree: Uri): ByteArray? {
		val file = find(tree, BackupFolderRule.CURRENT) ?: find(tree, BackupFolderRule.OLD_CURRENT) ?: return null
		return resolver.openInputStream(file)?.use { it.readBytes() } ?: throw FileNotFoundException()
	}

	/** Keeps the file already there as the previous copy, then replaces it. */
	fun write(tree: Uri, bytes: ByteArray, previous: ByteArray?) {
		if (previous != null) put(tree, BackupFolderRule.PREVIOUS, previous)
		put(tree, BackupFolderRule.CURRENT, bytes)
		for (old in listOf(BackupFolderRule.OLD_CURRENT, BackupFolderRule.OLD_PREVIOUS)) {
			// The new files are there, so an old one the provider will not delete is only untidy.
			runCatching { find(tree, old)?.let { DocumentsContract.deleteDocument(resolver, it) } }
		}
	}

	/** Where [tree] is, in words; [packages] knows the name of the app that keeps it. */
	fun place(tree: Uri, packages: PackageManager): String? {
		val id = DocumentsContract.getTreeDocumentId(tree)
		val parent = DocumentsContract.buildDocumentUriUsingTree(tree, id)
		val name = resolver.query(parent, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
			if (it.moveToFirst()) it.getString(0) else null
		}
		val provider = tree.authority?.let { packages.resolveContentProvider(it, 0) }?.applicationInfo?.loadLabel(packages)?.toString()
		return BackupFolderRule.place(tree.authority, id, name, provider)
	}

	private fun put(tree: Uri, name: String, bytes: ByteArray) {
		val target = find(tree, name) ?: create(tree, name)
		// "wt" truncates: a shorter file must not keep the tail of the longer one it replaces.
		(resolver.openOutputStream(target, "wt") ?: throw FileNotFoundException()).use { it.write(bytes) }
	}

	private fun create(tree: Uri, name: String): Uri {
		val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
		return DocumentsContract.createDocument(resolver, parent, MIME, name) ?: throw FileNotFoundException()
	}

	private fun find(tree: Uri, name: String): Uri? {
		val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
		val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
		val cursor = resolver.query(children, columns, null, null, null) ?: throw FileNotFoundException()
		cursor.use {
			while (it.moveToNext()) {
				if (it.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
			}
		}
		return null
	}

	private companion object {
		// Not a type the provider knows, so it keeps the name as given instead of adding an extension.
		const val MIME = "application/octet-stream"
	}
}
