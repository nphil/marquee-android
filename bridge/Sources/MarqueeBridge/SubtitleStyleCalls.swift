import Foundation
import MarqueeCore

/// A profile's subtitle style: the look in use and the presets it saved. The app keeps the two stored forms as this
/// writes them and sends them back with every call, so the rules and the format are the iPhone's.
enum SubtitleStyleCalls {
    static func handle(_ name: String, _ payload: Data) throws -> Data {
        func read<T: Decodable>(_ type: T.Type) throws -> T { try JSONDecoder().decode(type, from: payload) }
        switch name {
        case "subtitles.style":
            let call = try read(StyleCall.self)
            var style = call.stored.style
            let problem = call.action?.run(on: &style)
            return try Reply.ok(try StyleReply(style, problem: problem))
        case "subtitles.style.name":
            let call = try read(NameCall.self)
            let presets = Stored(look: nil, presets: call.presets).style.presets
            return try Reply.ok(NameReply(problem: presets.problem(with: call.name, for: call.id).map(ProblemReply.init)))
        case "subtitles.style.builtIns":
            return try Reply.ok(SubtitleLook.Preset.allCases.map(BuiltIn.init))
        default:
            throw BridgeError.unknownMethod(name)
        }
    }
}

/// What the app keeps for a profile, as text. A look an older version of the app wrote is read too, and text that
/// cannot be read counts as nothing chosen.
private struct Stored: Decodable {
    let look: String?
    let presets: String?

    var style: SubtitleStyle {
        func value<T: Decodable>(_ text: String?) -> T? {
            text.flatMap { try? JSONDecoder().decode(T.self, from: Data($0.utf8)) }
        }
        return SubtitleStyle(look: value(look) ?? SubtitleLook(), presets: value(presets) ?? SubtitlePresets())
    }
}

private struct StyleCall: Decodable {
    let stored: Stored
    let action: Action?

    struct Action: Decodable {
        enum Kind: String, Decodable { case builtIn, saved, save, update, rename, delete, reset }

        let kind: Kind
        /// The preset acted on; for `save`, the one replaced.
        let id: String?
        let name: String?

        func run(on style: inout SubtitleStyle) -> SubtitlePresets.Problem? {
            let id = id ?? ""
            do throws(SubtitlePresets.Problem) {
                switch kind {
                case .builtIn: if let preset = SubtitleLook.Preset(rawValue: id) { style.apply(preset) }
                case .saved: style.apply(id)
                case .save: try style.save(as: name ?? "", replacing: self.id)
                case .update: style.update(id)
                case .rename: try style.presets.rename(id, to: name ?? "")
                case .delete: style.presets.delete(id)
                case .reset: style.reset()
                }
                return nil
            } catch {
                return error
            }
        }
    }
}

private struct StyleReply: Encodable {
    let look: SubtitleLook
    let presets: [SubtitlePreset]
    /// `builtIn`, `saved`, `changed` or `custom`, and the preset meant.
    let selection: String
    let selected: String?
    let title: String
    let offersSave: Bool
    let suggestedName: String
    let resetTitle: String?
    let isFull: Bool
    let storedLook: String
    let storedPresets: String
    let problem: ProblemReply?

    init(_ style: SubtitleStyle, problem: SubtitlePresets.Problem?) throws {
        look = style.look
        presets = style.presets.all
        switch style.selection {
        case .builtIn(let preset): (selection, selected) = ("builtIn", preset.rawValue)
        case .saved(let preset): (selection, selected) = ("saved", preset.id)
        case .changed(let preset): (selection, selected) = ("changed", preset.id)
        case .custom: (selection, selected) = ("custom", nil)
        }
        title = style.title
        offersSave = style.offersSave
        suggestedName = style.suggestedName
        resetTitle = style.resetTitle
        isFull = style.presets.isFull
        storedLook = String(decoding: try JSONEncoder().encode(style.look), as: UTF8.self)
        storedPresets = String(decoding: try JSONEncoder().encode(style.presets), as: UTF8.self)
        self.problem = problem.map(ProblemReply.init)
    }
}

private struct NameCall: Decodable {
    let presets: String?
    let name: String
    /// The preset being renamed or replaced.
    let id: String?
}

private struct NameReply: Encodable {
    let problem: ProblemReply?
}

private struct ProblemReply: Encodable {
    /// `empty`, `tooLong`, `builtIn`, `taken` or `full`.
    let kind: String
    /// The profile's preset that has the name.
    let taken: String?
    let message: String

    init(_ problem: SubtitlePresets.Problem) {
        var taken: String?
        switch problem {
        case .empty: kind = "empty"
        case .tooLong: kind = "tooLong"
        case .builtIn: kind = "builtIn"
        case .taken(let id, _): (kind, taken) = ("taken", id)
        case .full: kind = "full"
        }
        self.taken = taken
        message = problem.message
    }
}

private struct BuiltIn: Encodable {
    let id: String
    let title: String
    let look: SubtitleLook

    init(_ preset: SubtitleLook.Preset) {
        id = preset.rawValue
        title = preset.title
        look = SubtitleLook(preset: preset)
    }
}
