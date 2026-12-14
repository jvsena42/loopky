import PhotosUI
import Shared
import SwiftUI

/// Cards from the reader's own notes, written by the model on the device. The ViewModel and the
/// notes belong to `AskAiScreen`, which decides when the screen is left and the review reached.
struct MaterialPane: View {
    let viewModel: MaterialImportViewModel
    let state: MaterialImportUiState?
    @Binding var draft: String

    @State private var isPickingFile = false
    @State private var isScanning = false
    @State private var photo: PhotosPickerItem?
    @State private var reading: Task<Void, Never>?

    var body: some View {
        MaterialImportView(
            state: state,
            text: Binding(
                get: { draft },
                set: { newValue in
                    draft = newValue
                    viewModel.onTextChanged(text: newValue)
                }
            ),
            photo: $photo,
            actions: MaterialImportActions(
                onAddFile: { isPickingFile = true },
                onTakePhoto: { isScanning = true },
                onDownloadModel: { viewModel.onDownloadModel() },
                onCreateCards: { viewModel.onCreateCards() },
                onReviewAnyway: { viewModel.onReviewAnyway() },
                onStop: {
                    reading?.cancel()
                    viewModel.onStop()
                }
            )
        )
        // Anything is selectable, as in the bulk import; the reader looks at the bytes.
        .fileImporter(isPresented: $isPickingFile, allowedContentTypes: [.item]) { result in
            guard let url = try? result.get() else { return }
            read(named: url.lastPathComponent) { try await MaterialReader.read(url) }
        }
        // A sheet, not a full-screen cover: a cover takes the screen below off the window, and its
        // `onDisappear` would release the ViewModel the scanned pages are meant for.
        .sheet(isPresented: $isScanning) {
            DocumentCamera { pages in
                isScanning = false
                if !pages.isEmpty { read(named: nil) { try await MaterialReader.read(pages: pages) } }
            }
            .ignoresSafeArea()
            .interactiveDismissDisabled()
        }
        .onChange(of: photo) { _, item in
            guard let item else { return }
            photo = nil
            read(named: nil) {
                guard let data = try await item.loadTransferable(type: Data.self) else {
                    throw MaterialReadError(reason: .unreadable)
                }
                return try await MaterialReader.read(data)
            }
        }
        .onDisappear { reading?.cancel() }
    }

    /// `name` is nil for a photo, whose file name is no title for a deck.
    private func read(named name: String?, _ extract: @escaping () async throws -> String) {
        guard state?.isBusy != true else { return }
        viewModel.onReadStarted()
        reading = Task {
            do {
                let text = try await extract()
                guard !Task.isCancelled else { return }
                viewModel.onTextRead(text: text, fileName: name)
                draft = (viewModel.state.value as? MaterialImportUiState)?.text ?? draft
            } catch {
                guard !Task.isCancelled else { return }
                viewModel.onReadFailed(reason: (error as? MaterialReadError)?.reason ?? .unreadable)
            }
        }
    }
}
