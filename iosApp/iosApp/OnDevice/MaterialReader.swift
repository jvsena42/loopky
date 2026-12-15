import PDFKit
import Shared
import Vision

struct MaterialReadError: Error {
    let reason: MaterialImportError
}

/// Gets the words out of a PDF, a presentation, a picture or plain text. Blank means there were none.
enum MaterialReader {

    static func read(_ url: URL) async throws -> String {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }

        let declaredSize = (try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
        guard declaredSize <= maxImportFileBytes else { throw MaterialReadError(reason: .toolarge) }
        guard let data = try? Data(contentsOf: url, options: .mappedIfSafe) else {
            throw MaterialReadError(reason: .unreadable)
        }
        return try await read(data)
    }

    /// The bytes decide, not the name: a file shared from a chat app often has the wrong extension.
    static func read(_ data: Data) async throws -> String {
        if data.starts(with: Array("%PDF".utf8)) { return try await readPdf(data) }
        if data.starts(with: Array("PK".utf8)) { return try readSlides(data) }
        if isPicture(data) { return try await readPicture(data) }
        guard let text = String(data: data, encoding: .utf8) else { throw MaterialReadError(reason: .unreadable) }
        return text
    }

    private static func readPicture(_ data: Data) async throws -> String {
        try await joined(textRequest().perform(on: data))
    }

    static func read(pages: [CGImage]) async throws -> String {
        var text = ""
        for page in pages { text += try await joined(textRequest().perform(on: page)) + "\n\n" }
        return text
    }

    /// A page's own text where it has any, and the picture of the page where it does not: a scan
    /// is a PDF of photographs.
    private static func readPdf(_ data: Data) async throws -> String {
        guard let document = PDFDocument(data: data), !document.isLocked else {
            throw MaterialReadError(reason: .unreadable)
        }
        var text = ""
        for index in 0..<document.pageCount where text.count <= Int(StudyMaterial.shared.MAX_CHARS) {
            guard let page = document.page(at: index) else { continue }
            let own = page.string ?? ""
            let isBlank = own.allSatisfy(\.isWhitespace)
            text += (isBlank ? try await readPicture(of: page) : own) + "\n\n"
        }
        return text
    }

    private static func readPicture(of page: PDFPage) async throws -> String {
        let bounds = page.bounds(for: .cropBox)
        let scale = pictureSide / max(bounds.width, bounds.height, 1)
        let size = CGSize(width: bounds.width * scale, height: bounds.height * scale)
        guard let image = page.thumbnail(of: size, for: .cropBox).cgImage else { return "" }
        return try await joined(textRequest().perform(on: image))
    }

    /// The shared reader opens a path, so it gets a copy of its own.
    private static func readSlides(_ data: Data) throws -> String {
        let copy = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: copy) }
        guard (try? data.write(to: copy)) != nil, let text = SlideReader.shared.read(path: copy.path) else {
            throw MaterialReadError(reason: .unreadable)
        }
        return text
    }

    private static func isPicture(_ data: Data) -> Bool {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return false }
        return CGImageSourceGetType(source) != nil && CGImageSourceGetCount(source) > 0
    }

    private static func textRequest() -> RecognizeTextRequest {
        var request = RecognizeTextRequest()
        request.automaticallyDetectsLanguage = true
        return request
    }

    private static func joined(_ lines: [RecognizedTextObservation]) -> String {
        lines.compactMap { $0.topCandidates(1).first?.string }.joined(separator: "\n")
    }

    /// Enough for a page of small print.
    private static let pictureSide: CGFloat = 2_400
}
