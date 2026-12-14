import PhotosUI
import Shared
import SwiftUI

struct MaterialImportActions {
    var onAddFile: () -> Void = {}
    var onTakePhoto: () -> Void = {}
    var onDownloadModel: () -> Void = {}
    var onCreateCards: () -> Void = {}
    var onReviewAnyway: () -> Void = {}
    var onStop: () -> Void = {}
}

struct MaterialImportView: View {
    /// Nil until the ViewModel's first state lands.
    let state: MaterialImportUiState?
    @Binding var text: String
    @Binding var photo: PhotosPickerItem?
    var actions = MaterialImportActions()

    @FocusState private var isEditing: Bool

    private var isBusy: Bool { state?.isBusy ?? false }

    var body: some View {
        VStack(spacing: 12) {
            editor
            // The keyboard leaves no room for both these and the notes.
            if !isEditing { sources }
            if let state { MaterialNotices(state: state, onDownloadModel: actions.onDownloadModel) }
            mainAction
        }
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button { isEditing = false } label: {
                    Image(systemName: "keyboard.chevron.compact.down")
                        .foregroundStyle(LoopkyColor.accentPrimary)
                }
                .accessibilityIdentifier("material_hide_keyboard")
            }
        }
    }

    private var editor: some View {
        TextEditor(text: $text)
            .font(.system(size: 14))
            .foregroundStyle(LoopkyColor.foregroundPrimary)
            .scrollContentBackground(.hidden)
            .focused($isEditing)
            .disabled(isBusy)
            .frame(maxHeight: .infinity)
            .padding(12)
            .background(RoundedRectangle(cornerRadius: 16).fill(LoopkyColor.surfaceCard))
            .overlay(
                RoundedRectangle(cornerRadius: 16).stroke(
                    isEditing ? LoopkyColor.accentPrimary : LoopkyColor.borderSubtle,
                    lineWidth: isEditing ? 2 : 1
                )
            )
            .overlay(alignment: .topLeading) {
                if text.isEmpty {
                    Text("material_placeholder")
                        .font(.system(size: 15))
                        .foregroundStyle(LoopkyColor.foregroundMuted)
                        .padding(.horizontal, 17)
                        .padding(.vertical, 20)
                        .allowsHitTesting(false)
                }
            }
            .accessibilityIdentifier("material_input")
    }

    private var sources: some View {
        VStack(spacing: 8) {
            HStack(spacing: 12) {
                Button("material_add_file", action: actions.onAddFile)
                    .accessibilityIdentifier("material_add_file")
                PhotosPicker(selection: $photo, matching: .images) { Text("image_sheet_photo") }
                    .accessibilityIdentifier("material_photo")
            }
            if DocumentCamera.isSupported {
                Button("material_take_photo", action: actions.onTakePhoto)
                    .accessibilityIdentifier("material_take_photo")
            }
            MaterialCaption(Text("material_formats"))
        }
        .buttonStyle(LoopkyOutlineButtonStyle(
            stroke: LoopkyColor.borderSubtle,
            foreground: LoopkyColor.foregroundPrimary,
            cornerRadius: 24
        ))
        .disabled(isBusy)
    }

    /// One button that is always the next thing to do, with the progress of whatever is running above it.
    @ViewBuilder
    private var mainAction: some View {
        if let state, state.isBusy {
            MaterialProgress(state: state)
            Button("material_stop", action: actions.onStop)
                .buttonStyle(.loopkySoft)
                .accessibilityIdentifier("material_stop")
        } else if state?.skipped != nil {
            Button("material_review", action: actions.onReviewAnyway)
                .buttonStyle(.loopkyFilled)
                .accessibilityIdentifier("material_review")
        } else {
            if !isEditing { MaterialCaption(Text("material_privacy")) }
            Button("material_create") {
                isEditing = false
                actions.onCreateCards()
            }
            .buttonStyle(.loopkyFilled)
            .disabled(state?.canCreate != true)
            .accessibilityIdentifier("material_create")
        }
    }
}
