import SwiftUI
import AntigravityData

/// `Settings › NotebookLM` subpage on iOS (`v2-ds-notebooklm` `prefs`):
/// - Connected: email card, Default notebook + `Preview every time` toggle card, coral `Disconnect` + explanation.
/// - Disconnected: 3 connect facts + `Connect Google` CTA.
public struct NotebookLmSettingsView: View {
    public let language: AppLanguage

    private var service: NotebookLmService { NotebookLmService.shared }
    @State private var prefs: NotebookLmPreferences = NotebookLmService.shared.loadPreferences()
    @State private var showNotebookPicker: Bool = false
    @State private var searchQuery: String = ""
    @State private var isConnecting: Bool = false
    @State private var customClientIdInput: String = NotebookLmService.shared.customClientId
    @State private var connectError: String? = nil

    public init(language: AppLanguage) {
        self.language = language
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s20) {
            if let email = service.connectedEmail, !email.isEmpty, service.isConnected {
                PocketIonGroupedCard(cornerRadius: PocketIonSpec.Corner.box) {
                    PocketIonListRow(title: email)
                        .accessibilityIdentifier("row-settings-notebooklm-email")
                }

                PocketIonGroupedCard(cornerRadius: PocketIonSpec.Corner.box) {
                    Button {
                        showNotebookPicker = true
                        if service.notebooks.isEmpty {
                            Task { _ = await service.loadNotebooks() }
                        }
                    } label: {
                        PocketIonListRow(
                            title: PocketIonWords.defaultNotebook(language),
                            trailingValue: (prefs.defaultNotebookTitle?.isEmpty == false ? prefs.defaultNotebookTitle : nil)
                                ?? PocketIonWords.chooseNotebook(language),
                            showsChevron: true
                        )
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("row-settings-notebooklm-default")

                    Divider().padding(.leading, PocketIonSpacing.s16)

                    PocketIonListRow(title: PocketIonWords.previewEveryTime(language)) {
                        Toggle("", isOn: Binding(
                            get: { prefs.previewEveryTime },
                            set: { next in
                                prefs.previewEveryTime = next
                                _ = service.updatePreferences { $0.previewEveryTime = next }
                            }
                        ))
                        .labelsHidden()
                        .tint(AntigravityTheme.statusDone)
                        .accessibilityIdentifier("switch-settings-notebooklm-preview")
                    }
                }

                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    PocketIonGroupedCard(cornerRadius: PocketIonSpec.Corner.box) {
                        Button {
                            service.disconnect()
                            prefs = service.loadPreferences()
                        } label: {
                            PocketIonListRow(
                                title: PocketIonWords.disconnect(language),
                                titleColor: AntigravityTheme.statusErrorText
                            )
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("btn-settings-notebooklm-disconnect")
                    }

                    Text(PocketIonWords.disconnectGoogleWhy(language))
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .padding(.horizontal, PocketIonSpacing.s4)
                }
            } else {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s4) {
                    Text(PocketIonWords.connectGoogleTitle(language))
                        .pocketIonFont(.headline)
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Text(PocketIonWords.connectGoogleWhy(language))
                        .pocketIonFont(.subhead)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                }

                PocketIonGroupedCard(cornerRadius: PocketIonSpec.Corner.box) {
                    PocketIonListRow(
                        leading: .bareSymbol(systemName: "eye", color: AntigravityTheme.inkSecondary),
                        title: PocketIonWords.onlyNotebooks(language),
                        subtitle: PocketIonWords.onlyNotebooksWhy(language),
                        subtitleLineLimit: 3
                    )
                    Divider().padding(.leading, 52)
                    PocketIonListRow(
                        leading: .bareSymbol(systemName: "lock.fill", color: AntigravityTheme.inkSecondary),
                        title: PocketIonWords.signInStaysHere(language),
                        subtitle: PocketIonWords.signInStaysHereWhy(language),
                        subtitleLineLimit: 3
                    )
                    Divider().padding(.leading, 52)
                    PocketIonListRow(
                        leading: .bareSymbol(systemName: "person.2.fill", color: AntigravityTheme.inkSecondary),
                        title: PocketIonWords.personalAccount(language),
                        subtitle: PocketIonWords.personalAccountWhy(language),
                        subtitleLineLimit: 3
                    )
                }

                if service.buildConfiguredClientId.isEmpty {
                    VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                        PocketIonGroupedCard(cornerRadius: PocketIonSpec.Corner.box) {
                            TextField("Google OAuth Client ID (xxx.apps.googleusercontent.com)", text: $customClientIdInput)
                                .pocketIonFont(.callout)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .autocorrectionDisabled()
                                #if canImport(UIKit)
                                .textInputAutocapitalization(.never)
                                .keyboardType(.URL)
                                #endif
                                .padding(.horizontal, PocketIonSpacing.s16)
                                .padding(.vertical, PocketIonSpacing.s12)
                                .accessibilityIdentifier("field-settings-notebooklm-client-id")
                        }
                        if let connectError, !connectError.isEmpty {
                            Text(connectError)
                                .pocketIonFont(.footnote)
                                .foregroundStyle(AntigravityTheme.statusErrorText)
                                .padding(.horizontal, PocketIonSpacing.s4)
                        }
                    }
                }

                Text(PocketIonWords.notebookRenamed(language))
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)

                notebookLmSolidButton(PocketIonWords.connectGoogle(language), isLoading: isConnecting) {
                    if service.buildConfiguredClientId.isEmpty {
                        service.setCustomClientId(customClientIdInput)
                    }
                    connectError = nil
                    isConnecting = true
                    Task {
                        let res = await service.signInWithGoogle(forceSelectAccount: false)
                        isConnecting = false
                        if case .failure(let err) = res {
                            if case .clientNotConfigured = err {
                                connectError = language.t(
                                    "Enter your Google Cloud OAuth Client ID above first.",
                                    "请先在上方填入你的 Google Cloud OAuth Client ID。"
                                )
                            } else {
                                connectError = language.t("Couldn't connect Google.", "无法连接 Google。")
                            }
                        }
                        prefs = service.loadPreferences()
                    }
                }
                .accessibilityIdentifier("btn-settings-notebooklm-connect")
            }
        }
        .onAppear {
            service.refreshConnectionState()
            prefs = service.loadPreferences()
        }
        .sheet(isPresented: $showNotebookPicker) {
            PocketIonModalSheet(
                .list,
                header: .search(PocketIonWords.searchNotebooks(language), text: $searchQuery),
                state: service.isLoadingNotebooks && service.notebooks.isEmpty ? .loading : .content,
                skeleton: .init(showsIcon: false, showsSecondLine: true)
            ) {
                let trimmed = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
                let list = trimmed.isEmpty
                    ? service.notebooks
                    : service.notebooks.filter { $0.displayName.localizedCaseInsensitiveContains(trimmed) }
                PocketIonSheetSection(PocketIonWords.allNotebooks(language)) {
                    ForEach(list) { nb in
                        Button {
                            prefs.defaultNotebookName = nb.name
                            prefs.defaultNotebookTitle = nb.displayName
                            _ = service.updatePreferences { p in
                                p.defaultNotebookName = nb.name
                                p.defaultNotebookTitle = nb.displayName
                            }
                            showNotebookPicker = false
                        } label: {
                            PocketIonListRow(
                                title: nb.displayName,
                                isSelected: nb.name == prefs.defaultNotebookName
                            )
                        }
                        .buttonStyle(.pocketIonRow)
                    }
                }
            } pinned: { EmptyView() }
        }
        .accessibilityIdentifier("settings-subpage-notebooklm")
    }
}
