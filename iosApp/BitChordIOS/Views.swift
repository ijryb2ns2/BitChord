import SwiftUI
import AVFoundation
import AVKit
import UIKit
import UniformTypeIdentifiers

struct ContentView: View {
    @EnvironmentObject private var player: PlayerManager
    @State private var showPlayer = false
    @AppStorage("appearance.colorScheme") private var colorScheme = "system"
    private var preferredScheme: ColorScheme? {
        switch colorScheme {
        case "light": return .light
        case "dark": return .dark
        default: return nil
        }
    }

    var body: some View {
        TabView {
            GuestHomeView()
                .tabItem { Label("首頁", systemImage: "house") }
            ExploreView()
                .tabItem { Label("探索", systemImage: "safari") }
            LibraryView()
                .tabItem { Label("音樂庫", systemImage: "music.note.list") }
            SearchView()
                .tabItem { Label("搜尋", systemImage: "magnifyingglass") }
        }
        // Android docks a mini-player above its navigation bar instead of
        // dedicating a tab to the full player.
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if let song = player.currentSong {
                HStack(spacing: 12) {
                    Button { showPlayer = true } label: {
                        HStack(spacing: 12) {
                            AsyncImage(url: song.thumbnailURL) { image in
                                image.resizable().scaledToFill()
                            } placeholder: { Color.gray.opacity(0.3) }
                            .frame(width: 44, height: 44)
                            .clipShape(RoundedRectangle(cornerRadius: 6))
                            VStack(alignment: .leading, spacing: 2) {
                                Text(song.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                                Text(song.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("開啟正在播放：\(song.title)，\(song.artist)")
                    Button { player.togglePlayPause() } label: {
                        Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                            .frame(width: 40, height: 44)
                    }
                    .accessibilityLabel(player.isPlaying ? "暫停" : "播放")
                    Button { player.next() } label: {
                        Image(systemName: "forward.end.fill").frame(width: 40, height: 44)
                    }
                    .disabled(player.nextSong == nil && player.repeatMode != .all)
                    .accessibilityLabel("下一首")
                }
                .padding(.horizontal, 12).padding(.vertical, 8)
                .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16))
                .padding(.horizontal, 10).padding(.bottom, 6)
            }
        }
        .fullScreenCover(isPresented: $showPlayer) {
            ZStack(alignment: .topLeading) {
                NowPlayingView()
                Button { showPlayer = false } label: {
                    Image(systemName: "chevron.down")
                        .font(.headline).frame(width: 44, height: 44)
                        .background(.regularMaterial, in: Circle())
                }
                .accessibilityLabel("關閉播放畫面")
                .padding(.leading, 16).padding(.top, 8)
            }
        }
        .environmentObject(player.library)
        .environmentObject(player.offline)
        .preferredColorScheme(preferredScheme)
    }
}

private struct LibraryBackupDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var data: Data
    init(data: Data) { self.data = data }
    init(configuration: ReadConfiguration) throws {
        guard let data = configuration.file.regularFileContents, data.count <= 5_000_000 else { throw LocalLibrary.BackupError.tooLarge }
        self.data = data
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

/// Android-style categories show only controls currently supported on iOS.
private enum IOSSettingsCategory: String, CaseIterable, Identifiable {
    case downloads = "下載", playback = "播放", content = "內容偏好", appearance = "外觀", data = "你的資料"
    var id: String { rawValue }
    var icon: String {
        switch self {
        case .downloads: return "arrow.down.circle"
        case .playback: return "play.circle"
        case .content: return "text.quote"
        case .appearance: return "paintpalette"
        case .data: return "externaldrive"
        }
    }
    var searchTerms: String {
        switch self {
        case .downloads: return "下載 離線 歌曲 管理 行動數據 wifi 計費 網路 download offline cellular"
        case .playback: return "播放 速度 音高 重複 睡眠 定時 轉場 淡入 淡出 automix playback crossfade"
        case .content: return "內容 歌詞 翻譯 繁體中文 lyrics translation"
        case .appearance: return "外觀 主題 深色 淺色 夜間 動態 封面 appearance artwork dark light theme"
        case .data: return "資料 音樂庫 歌單 收藏 備份 匯出 匯入 最近播放 紀錄 addon data backup history"
        }
    }
}

struct GlobalSettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    private var matchingCategories: [IOSSettingsCategory] {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return IOSSettingsCategory.allCases.filter {
            term.isEmpty || $0.rawValue.localizedCaseInsensitiveContains(term) || $0.searchTerms.localizedCaseInsensitiveContains(term)
        }
    }
    var body: some View {
        NavigationStack {
            List {
                ForEach(matchingCategories) { category in
                    NavigationLink {
                        IOSSettingsDetails(category: category)
                    } label: {
                        Label(category.rawValue, systemImage: category.icon)
                    }
                }
                if matchingCategories.isEmpty {
                    Text("沒有符合的已移植設定。").foregroundStyle(.secondary)
                }
                Section {
                    Text("僅顯示已移植的設定；Android 其他項目仍在開發中。")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("設定")
            .searchable(text: $query, prompt: "搜尋設定分類")
            .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button("完成") { dismiss() } } }
        }
    }
}

private struct IOSSettingsDetails: View {
    let category: IOSSettingsCategory
    @EnvironmentObject private var player: PlayerManager
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var offline: OfflineStore
    @AppStorage("downloads.unmeteredOnly") private var unmeteredOnly = false
    @AppStorage("appearance.colorScheme") private var colorScheme = "system"
    @AppStorage("lyrics.translation.enabled") private var translateLyrics = true
    @AppStorage("history.recording.enabled") private var recordHistory = true
    @AppStorage("artwork.foregroundMotion.enabled") private var foregroundMotion = true
    @AppStorage("mix.enabled") private var defaultMixEnabled = false
    @AppStorage("mix.seconds") private var defaultMixSeconds = 6.0
    @AppStorage("mix.curve") private var defaultMixCurve = "smooth"
    @State private var showSleepTimer = false
    @State private var backupDocument: LibraryBackupDocument?
    @State private var exporting = false
    @State private var importing = false
    @State private var readingBackup = false
    @State private var pendingBackup: Data?
    @State private var confirmRestore = false
    @State private var backupMessage: String?

    private let speeds: [Float] = [0.5, 0.75, 1, 1.25, 1.5, 2]
    private var switching: Bool { player.isSwitchingVideo || player.isAddonSwitching }

    var body: some View {
            Form {
                if category == .downloads {
                    Section {
                        Toggle("限制行動數據及計費網路", isOn: $unmeteredOnly)
                        LabeledContent("已下載歌曲", value: "\(offline.tracks.count) 首")
                        if let song = offline.activeSong {
                            LabeledContent("目前下載", value: song.title)
                        }
                        NavigationLink {
                            OfflineLibraryView()
                        } label: {
                            Label("管理已下載歌曲", systemImage: "arrow.down.circle")
                        }
                    } header: {
                        Text("下載")
                    } footer: {
                        Text("限制開啟後，解析音源及下載都不使用行動數據或 iOS 判定為計費的網路，並允許其他非計費網路（不只 Wi-Fi）。設定只影響之後開始的下載，變更不會中斷目前下載。若無允許的網路可能失敗，請稍後重試。一次只能前景下載一首，單首上限 200 MB；不支援自動下載或下載品質設定。")
                    }
                }
                if category == .playback {
                Section {
                    Picker("播放速度", selection: Binding(
                        get: { player.playbackSpeed },
                        set: { player.setPlaybackSpeed($0) }
                    )) {
                        ForEach(speeds, id: \.self) { speed in
                            Text(String(format: "%g×", speed)).tag(speed)
                        }
                    }.disabled(switching)
                    Picker("變速時的音高", selection: Binding(
                        get: { player.pitchFollowsSpeed },
                        set: { player.setPitchFollowsSpeed($0) }
                    )) {
                        Text("盡量保持音高").tag(false)
                        Text("音高隨速度變化").tag(true)
                    }.disabled(switching)
                    Picker("重複播放", selection: Binding(
                        get: { player.repeatMode },
                        set: { player.setRepeatMode($0) }
                    )) {
                        Text("關閉").tag(PlayerManager.RepeatMode.off)
                        Text("重複佇列").tag(PlayerManager.RepeatMode.all)
                        Text("重複單曲").tag(PlayerManager.RepeatMode.one)
                    }.disabled(switching)
                    Button { showSleepTimer = true } label: {
                        HStack {
                            Text("睡眠定時器")
                            Spacer()
                            if player.sleepAfterCurrentTrack { Text("本曲結束").foregroundStyle(.secondary) }
                            else if player.sleepDeadline != nil { Text("已開啟").foregroundStyle(.secondary) }
                            else { Text("關閉").foregroundStyle(.secondary) }
                        }
                    }
                    .sheet(isPresented: $showSleepTimer) { SleepTimerView() }
                } header: {
                    Text("播放")
                } footer: {
                    Text("播放速度和音高模式只在本次執行期間保留。非 1× 時會暫停自動轉場；重複模式會保存。")
                }

                Section {
                    Toggle("預設啟用淡入淡出", isOn: Binding(
                        get: { defaultMixEnabled },
                        set: { defaultMixEnabled = $0; player.refreshMixDefaults() }
                    )).disabled(switching)
                    HStack {
                        Text("預設轉場時間")
                        Spacer()
                        Text("\(Int(defaultMixSeconds.isFinite ? min(12, max(2, defaultMixSeconds)) : 6)) 秒")
                            .foregroundStyle(.secondary)
                    }
                    Slider(value: Binding(
                        get: { defaultMixSeconds.isFinite ? min(12, max(2, defaultMixSeconds)) : 6 },
                        set: { defaultMixSeconds = $0; player.refreshMixDefaults() }
                    ), in: 2...12, step: 1)
                    .disabled(switching || !defaultMixEnabled)
                    Picker("預設音量曲線", selection: Binding(
                        get: { defaultMixCurve == "linear" ? "linear" : "smooth" },
                        set: { defaultMixCurve = $0; player.refreshMixDefaults() }
                    )) {
                        Text("平滑").tag("smooth")
                        Text("線性").tag("linear")
                    }.disabled(switching || !defaultMixEnabled)
                } header: {
                    Text("轉場預設值")
                } footer: {
                    Text("只影響沒有儲存個別設定的歌曲組合；波形接點與 BPM 同步仍在播放頁歌名旁的 ⋯ → AutoMix／編輯轉場設定。")
                }

                }
                if category == .content {
                Section {
                    Toggle("自動翻譯成繁體中文", isOn: $translateLyrics)
                } header: {
                    Text("歌詞")
                } footer: {
                    Text("開啟歌詞時向 LRCLIB 查詢。啟用翻譯會把歌詞文字傳送至 Google 的非官方翻譯服務；結果和可用性不保證。")
                }

                }
                if category == .appearance {
                Section {
                    Picker("外觀模式", selection: $colorScheme) {
                        Text("跟隨系統").tag("system")
                        Text("淺色").tag("light")
                        Text("深色").tag("dark")
                    }
                    Toggle("播放頁動態封面", isOn: $foregroundMotion)
                } header: {
                    Text("外觀")
                } footer: {
                    Text("僅控制 App 播放頁的動畫顯示；不控制 iOS 鎖屏動畫或 Apple Music 封面查找。")
                }

                }
                if category == .data {
                Section {
                    Toggle("記錄最近播放", isOn: $recordHistory)
                    NavigationLink { LocalHistoryView() } label: { Label("管理最近播放", systemImage: "clock.arrow.circlepath") }
                } header: {
                    Text("播放紀錄")
                } footer: {
                    Text("紀錄只儲存在本機，不會同步至 YouTube Music。關閉後不再新增，既有紀錄可在音樂庫中清除。")
                }

                Section {
                    LabeledContent("音樂庫", value: "僅保存在此裝置")
                    LabeledContent("Addon 來源", value: "從播放頁手動連接")
                    Button("匯出本機音樂庫備份") {
                        do {
                            backupDocument = LibraryBackupDocument(data: try library.exportBackup())
                            exporting = true
                        } catch { backupMessage = error.localizedDescription }
                    }.disabled(readingBackup)
                    Button("匯入本機音樂庫備份") { importing = true }.disabled(readingBackup)
                    if readingBackup { ProgressView("讀取備份中…") }
                    if let backupMessage { Text(backupMessage).font(.caption).foregroundStyle(.secondary) }
                } header: {
                    Text("資料與來源")
                } footer: {
                    Text("備份只包含本機收藏、歌單與最近播放，不含音檔、帳號、設定或轉場；匯入會取代這些本機資料。Addon 網址不會儲存。")
                }

                Section {
                    Text("iOS 版本仍在開發中。登入與 Android 的完整設定尚未移植；此頁只顯示目前可用的控制。")
                        .foregroundStyle(.secondary)
                } header: {
                    Text("關於此版本")
                }
                }
            }
            .navigationTitle(category.rawValue)
            .fileExporter(isPresented: $exporting, document: backupDocument,
                          contentType: .json, defaultFilename: "BitChord-library") { result in
                if case .failure(let error) = result { backupMessage = error.localizedDescription }
            }
            .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
                switch result {
                case .failure(let error): backupMessage = error.localizedDescription
                case .success(let url):
                    readingBackup = true
                    backupMessage = nil
                    Task {
                        do {
                            let data = try await Task.detached(priority: .userInitiated) { () throws -> Data in
                                let accessed = url.startAccessingSecurityScopedResource()
                                defer { if accessed { url.stopAccessingSecurityScopedResource() } }
                                let handle = try FileHandle(forReadingFrom: url)
                                defer { try? handle.close() }
                                var data = Data()
                                while true {
                                    let remaining = 5_000_001 - data.count
                                    guard remaining > 0 else { throw LocalLibrary.BackupError.tooLarge }
                                    let chunk = try handle.read(upToCount: min(64 * 1024, remaining)) ?? Data()
                                    if chunk.isEmpty { break }
                                    data.append(chunk)
                                    guard data.count <= 5_000_000 else { throw LocalLibrary.BackupError.tooLarge }
                                }
                                return data
                            }.value
                            pendingBackup = data
                            confirmRestore = true
                        } catch { backupMessage = error.localizedDescription }
                        readingBackup = false
                    }
                }
            }
            .confirmationDialog("取代本機收藏、歌單與最近播放？", isPresented: $confirmRestore, titleVisibility: .visible) {
                Button("取代並匯入", role: .destructive) {
                    guard let data = pendingBackup else { return }
                    do { try library.restoreBackup(data); backupMessage = "本機音樂庫已匯入。" }
                    catch { backupMessage = error.localizedDescription }
                    pendingBackup = nil
                }
                Button("取消", role: .cancel) { pendingBackup = nil }
            } message: {
                Text("此操作會覆蓋這台裝置的收藏、歌單與最近播放。建議先匯出備份。")
            }
    }
}

struct BrowseItemRow: View {
    let item: InnerTubeClient.BrowseItem
    var body: some View {
        HStack(spacing: 12) {
            AsyncImage(url: item.thumbnailURL) { image in
                image.resizable().aspectRatio(contentMode: .fill)
            } placeholder: { Color.gray.opacity(0.25) }
            .frame(width: 52, height: 52).clipShape(RoundedRectangle(cornerRadius: 6))
            VStack(alignment: .leading, spacing: 2) {
                Text(item.title).lineLimit(2)
                if !item.subtitle.isEmpty {
                    Text(item.subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                }
            }
        }
    }
}

private struct GuestBrowseContents: View {
    let content: InnerTubeClient.BrowseContent
    @EnvironmentObject private var player: PlayerManager
    var body: some View {
        if !content.items.isEmpty {
            Section("專輯、歌手與歌單") {
                ForEach(content.items) { item in
                    NavigationLink { GuestBrowseView(item: item) } label: { BrowseItemRow(item: item) }
                }
            }
        }
        if !content.songs.isEmpty {
            Section("歌曲") {
                ForEach(content.songs) { song in
                    HStack {
                        Button { player.play(song, in: content.songs) } label: { SongRow(song: song) }
                            .buttonStyle(.plain)
                        SongOptionsMenu(song: song)
                    }
                }
            }
        }
        if content.items.isEmpty && content.songs.isEmpty {
            Text("目前沒有可顯示的項目。").foregroundStyle(.secondary)
        }
    }
}

struct GuestHomeView: View {
    @State private var content: InnerTubeClient.BrowseContent?
    @State private var loading = false
    @State private var errorMessage: String?
    @State private var showSettings = false

    var body: some View {
        NavigationStack {
            List {
                Section { Text("訪客首頁；尚未登入，因此不是個人化推薦。")
                    .font(.caption).foregroundStyle(.secondary) }
                if loading { ProgressView("載入中…") }
                if let errorMessage {
                    Text(errorMessage).foregroundStyle(.secondary)
                    Button("重試") { Task { await load() } }
                }
                if let content { GuestBrowseContents(content: content) }
            }
            .navigationTitle("首頁")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button { showSettings = true } label: { Image(systemName: "gearshape") }
                        .accessibilityLabel("設定")
                }
            }
            .sheet(isPresented: $showSettings) { GlobalSettingsView() }
            .task { if content == nil { await load() } }
            .refreshable { await load() }
        }
    }

    private func load() async {
        guard !loading else { return }
        loading = true; errorMessage = nil
        defer { loading = false }
        do {
            let result = try await InnerTubeClient.shared.browse(id: "FEmusic_home")
            guard !Task.isCancelled else { return }
            content = result
        } catch {
            guard !Task.isCancelled else { return }
            errorMessage = "無法載入首頁：\(error.localizedDescription)"
        }
    }
}

/// Guest version of Android's mood and genre Explore screen.
struct ExploreView: View {
    @State private var sections: [InnerTubeClient.ExploreSection] = []
    @State private var loading = false
    @State private var loaded = false
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Text("訪客探索：分類內容由 YouTube Music 提供，尚未個人化。")
                        .font(.caption).foregroundStyle(.secondary)
                }
                if loading { ProgressView("載入中…") }
                if let errorMessage {
                    Text(errorMessage).foregroundStyle(.secondary)
                    Button("重試") { Task { await load() } }
                }
                ForEach(Array(sections.enumerated()), id: \.offset) { _, section in
                    Section(section.title) {
                        ForEach(section.items) { genre in
                            NavigationLink {
                                GuestBrowseView(item: genre.browseItem)
                            } label: {
                                Label(genre.title, systemImage: "music.note")
                            }
                        }
                    }
                }
                if loaded && sections.isEmpty && !loading && errorMessage == nil {
                    Text("目前沒有可顯示的分類。")
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("探索")
            .task { if !loaded { await load() } }
            .refreshable { await load() }
        }
    }

    private func load() async {
        guard !loading else { return }
        loading = true
        errorMessage = nil
        defer { loading = false }
        do {
            let result = try await InnerTubeClient.shared.explore()
            guard !Task.isCancelled else { return }
            sections = result
            loaded = true
        } catch {
            guard !Task.isCancelled else { return }
            errorMessage = "無法載入探索分類：\(error.localizedDescription)"
        }
    }
}

struct GuestBrowseView: View {
    let item: InnerTubeClient.BrowseItem
    @State private var content: InnerTubeClient.BrowseContent?
    @State private var loading = false
    @State private var errorMessage: String?

    var body: some View {
        List {
            Section {
                BrowseItemRow(item: item)
                Text("訪客瀏覽：只顯示目前取得的頁面，可能包含推薦項目或缺少後續內容。")
                    .font(.caption).foregroundStyle(.secondary)
            }
            if loading { ProgressView("載入中…") }
            if let errorMessage {
                Text(errorMessage).foregroundStyle(.secondary)
                Button("重試") { Task { await load() } }
            }
            if let content { GuestBrowseContents(content: content) }
        }
        .navigationTitle(item.title)
        .task(id: item.id) { await load() }
        .refreshable { await load() }
    }

    private func load() async {
        guard !loading else { return }
        loading = true; errorMessage = nil
        defer { loading = false }
        do {
            let result = try await InnerTubeClient.shared.browse(id: item.id, params: item.params)
            guard !Task.isCancelled else { return }
            content = result
        } catch {
            guard !Task.isCancelled else { return }
            errorMessage = "無法載入頁面：\(error.localizedDescription)"
        }
    }
}

struct SearchView: View {
    @EnvironmentObject private var player: PlayerManager
    @State private var query = ""
    @State private var results: [Song] = []
    @State private var browseResults: [InnerTubeClient.BrowseItem] = []
    @State private var isSearching = false
    @State private var errorMessage: String?
    @State private var filter: InnerTubeClient.SearchFilter = .all
    @State private var searchTask: Task<Void, Never>?
    @State private var searchGeneration = 0

    var body: some View {
        NavigationStack {
            List {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(InnerTubeClient.SearchFilter.allCases) { item in
                            Button { filter = item } label: {
                                Text(item.label).font(.subheadline.weight(.medium))
                                    .padding(.horizontal, 16).padding(.vertical, 8)
                                    .background(filter == item ? Color.accentColor.opacity(0.22) : Color.secondary.opacity(0.12), in: Capsule())
                            }
                            .buttonStyle(.plain)
                            .accessibilityAddTraits(filter == item ? .isSelected : [])
                        }
                    }
                }
                .listRowSeparator(.hidden)
                if let errorMessage {
                    Text(errorMessage)
                        .foregroundStyle(.red)
                }
                if !browseResults.isEmpty {
                    Section("專輯、歌手與歌單") {
                        ForEach(browseResults) { item in
                            NavigationLink { GuestBrowseView(item: item) } label: { BrowseItemRow(item: item) }
                        }
                    }
                }
                ForEach(results) { song in
                    HStack {
                        Button { player.play(song, in: results) } label: {
                            SongRow(song: song)
                        }
                        .buttonStyle(.plain)
                        SongOptionsMenu(song: song)
                    }
                }
            }
            .navigationTitle("搜尋")
            .searchable(text: $query, prompt: "搜尋 YouTube Music")
            .onSubmit { startSearch() }
            .onChange(of: filter) { _ in
                if !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { startSearch() }
            }
            .onDisappear { searchTask?.cancel(); isSearching = false }
            .overlay {
                if isSearching {
                    ProgressView()
                }
            }
        }
    }

    private func startSearch() {
        searchTask?.cancel()
        searchGeneration += 1
        let token = searchGeneration
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !q.isEmpty else { results = []; browseResults = []; isSearching = false; errorMessage = nil; return }
        let selected = filter
        isSearching = true
        errorMessage = nil
        results = []
        browseResults = []
        searchTask = Task {
            do {
                let found = try await InnerTubeClient.shared.search(query: q, filter: selected)
                guard !Task.isCancelled, searchGeneration == token else { return }
                results = found.songs
                browseResults = found.items
                if found.songs.isEmpty && found.items.isEmpty { errorMessage = "找不到結果。" }
            } catch {
                guard !Task.isCancelled, searchGeneration == token else { return }
                errorMessage = error.localizedDescription
            }
            isSearching = false
        }
    }

}

/// Actions shared by search, the local library and the player.
struct SongOptionsMenu: View {
    let song: Song
    @EnvironmentObject private var player: PlayerManager
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var offline: OfflineStore

    var body: some View {
        Menu {
            Button { player.enqueue(song, playNext: true) } label: {
                Label("Play next", systemImage: "text.insert")
            }.disabled(player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
            Button { player.enqueue(song, playNext: false) } label: {
                Label("Add to queue", systemImage: "text.badge.plus")
            }.disabled(player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
            if offline.localURL(for: song) == nil {
                Button { offline.download(song) } label: {
                    Label("下載供離線播放", systemImage: "arrow.down.circle")
                }.disabled(offline.activeSong != nil)
            } else {
                Label("已下載", systemImage: "checkmark.circle")
            }
            Button { library.toggleFavorite(song) } label: {
                Label(library.isFavorite(song) ? "Remove from favorites" : "Add to favorites",
                      systemImage: library.isFavorite(song) ? "heart.slash" : "heart")
            }.disabled(!library.canEdit)
            if !library.playlists.isEmpty {
                Menu("Add to local playlist") {
                    ForEach(library.playlists) { playlist in
                        Button(playlist.name) { library.add(song, to: playlist.id) }
                            .disabled(!library.canEdit || playlist.songs.contains { $0.id == song.id })
                    }
                }
            }
        } label: {
            Image(systemName: "ellipsis").padding(8)
        }
        .accessibilityLabel("Options for \(song.title)")
    }
}

struct LibraryView: View {
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var offline: OfflineStore
    @State private var creatingPlaylist = false
    @State private var playlistName = ""

    var body: some View {
        NavigationStack {
            List {
                if let error = library.storageError {
                    Text(error).foregroundStyle(.red)
                }
                Section {
                    NavigationLink {
                        LocalFavoritesView()
                    } label: {
                        Label("Favorites (\(library.favorites.count))", systemImage: "heart")
                    }
                    NavigationLink {
                        LocalHistoryView()
                    } label: {
                        Label("最近播放 (\(library.recent.count))", systemImage: "clock.arrow.circlepath")
                    }
                    NavigationLink {
                        OfflineLibraryView()
                    } label: {
                        Label("已下載 (\(offline.tracks.count))", systemImage: "arrow.down.circle")
                    }
                }
                Section("Local playlists") {
                    if library.playlists.isEmpty {
                        Text("Create a playlist, then add songs from search.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(library.playlists) { playlist in
                        NavigationLink {
                            LocalPlaylistView(id: playlist.id)
                        } label: {
                            VStack(alignment: .leading) {
                                Text(playlist.name)
                                Text("\(playlist.songs.count) songs")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .onDelete { library.deletePlaylists(at: $0) }
                }
                Section {
                    Text("Stored on this device only. Not synced with YouTube Music.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("音樂庫")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button { playlistName = ""; creatingPlaylist = true } label: {
                        Label("New playlist", systemImage: "plus")
                    }.disabled(!library.canEdit)
                }
            }
            .alert("New local playlist", isPresented: $creatingPlaylist) {
                TextField("Name", text: $playlistName)
                Button("Create") { library.createPlaylist(playlistName) }
                Button("Cancel", role: .cancel) { }
            }
        }
    }
}

struct OfflineLibraryView: View {
    @EnvironmentObject private var offline: OfflineStore
    @EnvironmentObject private var player: PlayerManager
    @State private var pendingRemoval: OfflineTrack?

    var body: some View {
        List {
            if let song = offline.activeSong {
                Section("正在下載") {
                    Text(song.title)
                    if offline.expectedBytes > 0 {
                        ProgressView(value: Double(offline.bytesWritten), total: Double(offline.expectedBytes))
                    } else { ProgressView() }
                    Text(ByteCountFormatter.string(fromByteCount: offline.bytesWritten, countStyle: .file))
                        .font(.caption).foregroundStyle(.secondary)
                    Button("取消下載", role: .cancel) { offline.cancel() }
                }
            }
            if let message = offline.message { Text(message).font(.caption).foregroundStyle(.secondary) }
            Section("離線歌曲") {
                if offline.tracks.isEmpty { Text("尚未下載歌曲。").foregroundStyle(.secondary) }
                ForEach(offline.tracks) { entry in
                    HStack {
                        Button {
                            player.play(entry.song, in: offline.tracks.map { $0.song })
                        } label: {
                            VStack(alignment: .leading) {
                                SongRow(song: entry.song)
                                Text(offline.localURL(for: entry.song) == nil ? "檔案不存在，播放會嘗試連線" : ByteCountFormatter.string(fromByteCount: entry.bytes, countStyle: .file))
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }.buttonStyle(.plain)
                        Button(role: .destructive) { pendingRemoval = entry } label: {
                            Image(systemName: "trash")
                        }.accessibilityLabel("刪除 \(entry.song.title) 的下載")
                    }
                }
            }
            Section {
                Text("僅儲存在這台裝置，備份不包含音檔。下載需網路並可能消耗行動數據；受保護或不支援的串流無法下載。")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("已下載")
        .confirmationDialog("移除下載？", isPresented: Binding(
            get: { pendingRemoval != nil },
            set: { if !$0 { pendingRemoval = nil } }
        ), titleVisibility: .visible) {
            Button("移除本機檔案", role: .destructive) {
                if let entry = pendingRemoval { offline.remove(entry) }
                pendingRemoval = nil
            }
            Button("取消", role: .cancel) { pendingRemoval = nil }
        } message: { Text("不會刪除收藏或歌單。") }
    }
}

struct LocalHistoryView: View {
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var player: PlayerManager
    @AppStorage("history.recording.enabled") private var recordHistory = true
    @State private var confirmClear = false

    var body: some View {
        List {
            if let error = library.historyError { Text(error).foregroundStyle(.red) }
            if !recordHistory { Text("目前已關閉播放紀錄。可在設定重新開啟。").foregroundStyle(.secondary) }
            if library.recent.isEmpty { Text("尚無最近播放的歌曲。").foregroundStyle(.secondary) }
            ForEach(library.recent) { entry in
                HStack {
                    Button {
                        player.play(entry.song, in: library.recent.map { $0.song })
                    } label: {
                        VStack(alignment: .leading, spacing: 3) {
                            SongRow(song: entry.song)
                            Text(entry.playedAt, style: .relative)
                                .font(.caption2).foregroundStyle(.secondary)
                        }
                    }.buttonStyle(.plain)
                    SongOptionsMenu(song: entry.song)
                }
            }
            .onDelete { library.removeRecent(at: $0) }
            Text("僅保存在此裝置，最多顯示 100 首不同歌曲；不代表已下載。")
                .font(.caption).foregroundStyle(.secondary)
        }
        .navigationTitle("最近播放")
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button("清除") { confirmClear = true }
                    .disabled(library.recent.isEmpty || !library.canEditHistory)
            }
        }
        .confirmationDialog("清除所有本機播放紀錄？", isPresented: $confirmClear, titleVisibility: .visible) {
            Button("清除紀錄", role: .destructive) { library.clearRecent() }
            Button("取消", role: .cancel) { }
        } message: {
            Text("不會刪除收藏或歌單。")
        }
    }
}

struct LocalFavoritesView: View {
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var player: PlayerManager
    var body: some View {
        List {
            if library.favorites.isEmpty {
                Text("No favorites yet. Add songs from search.").foregroundStyle(.secondary)
            }
            ForEach(library.favorites) { song in
                HStack {
                    Button { player.play(song, in: library.favorites) } label: { SongRow(song: song) }
                        .buttonStyle(.plain)
                    SongOptionsMenu(song: song)
                }
            }
        }.navigationTitle("Favorites")
    }
}

struct LocalPlaylistView: View {
    let id: UUID
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var player: PlayerManager
    @State private var showRename = false
    @State private var editedName = ""

    var body: some View {
        let playlist = library.playlists.first { $0.id == id }
        List {
            if let playlist {
                if playlist.songs.isEmpty {
                    Text("尚無歌曲。可從搜尋結果的選單加入。")
                        .foregroundStyle(.secondary)
                } else {
                    Section {
                        HStack {
                            Button { play(playlist.songs, shuffled: false) } label: {
                                Label("全部播放", systemImage: "play.fill")
                            }
                            Spacer()
                            Button { play(playlist.songs, shuffled: true) } label: {
                                Label("隨機播放", systemImage: "shuffle")
                            }
                        }
                    }
                }
                Section("歌曲") {
                    ForEach(playlist.songs) { song in
                        HStack {
                            Button { player.play(song, in: playlist.songs) } label: { SongRow(song: song) }
                                .buttonStyle(.plain)
                            SongOptionsMenu(song: song)
                        }
                    }
                    .onDelete { library.removeSongs(at: $0, from: id) }
                    .onMove { library.moveSongs(from: $0, to: $1, in: id) }
                }
                Section {
                    Text("隨機播放會為本次佇列產生隨機順序，不會改變歌單。歌單編輯也不會改變已建立的播放佇列。")
                        .font(.caption).foregroundStyle(.secondary)
                }
            } else {
                Text("這個歌單已不存在。").foregroundStyle(.secondary)
            }
        }
        .navigationTitle(playlist?.name ?? "歌單")
        .toolbar {
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                Button("重新命名") {
                    editedName = playlist?.name ?? ""
                    showRename = true
                }.disabled(!library.canEdit || playlist == nil)
                EditButton().disabled(!library.canEdit || (playlist?.songs.isEmpty ?? true))
            }
        }
        .alert("重新命名歌單", isPresented: $showRename) {
            TextField("歌單名稱", text: $editedName)
            Button("儲存") { library.renamePlaylist(id, to: editedName) }
            Button("取消", role: .cancel) { }
        } message: {
            Text("名稱不能是空白。")
        }
    }

    private func play(_ songs: [Song], shuffled: Bool) {
        let queue = shuffled ? songs.shuffled() : songs
        guard let first = queue.first else { return }
        player.play(first, in: queue)
    }
}

struct SongRow: View {
    let song: Song

    var body: some View {
        HStack(spacing: 12) {
            AsyncImage(url: song.thumbnailURL) { phase in
                switch phase {
                case .success(let image):
                    image
                        .resizable()
                        .aspectRatio(contentMode: .fill)
                case .failure:
                    Color.gray
                case .empty:
                    Color.gray.opacity(0.3)
                @unknown default:
                    Color.gray
                }
            }
            .frame(width: 48, height: 48)
            .clipShape(RoundedRectangle(cornerRadius: 6))

            VStack(alignment: .leading, spacing: 2) {
                Text(song.title)
                    .lineLimit(1)
                Text(song.artist)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }

            Spacer()

            if let durationText = song.durationText {
                Text(durationText)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }
}

struct PlaybackQueueView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if let song = player.currentSong {
                    Section("Now playing") { SongRow(song: song) }
                }
                Section("Up next") {
                    if player.upcomingSongs.count > 1 {
                        Button { player.shuffleUpcoming() } label: {
                            Label("隨機排列接下來的歌曲", systemImage: "shuffle")
                        }
                        .disabled(player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
                    }
                    if player.upcomingSongs.isEmpty {
                        Text("No upcoming songs. Add songs from search.")
                            .foregroundStyle(.secondary)
                    } else {
                        // Index identity permits repeated occurrences of the same song.
                        ForEach(Array(player.upcomingSongs.enumerated()), id: \.offset) { offset, song in
                            Button { player.playUpcoming(at: offset) } label: {
                                SongRow(song: song)
                            }
                            .buttonStyle(.plain)
                            .disabled(player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
                        }
                        .onDelete { player.removeUpcoming(at: $0) }
                        .onMove { player.moveUpcoming(from: $0, to: $1) }
                    }
                }
                if player.isMixing || player.isSwitchingVideo {
                    Text("Queue editing is unavailable during a transition or video switch.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Queue")
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    EditButton().disabled(player.isMixing || player.isSwitchingVideo || player.upcomingSongs.isEmpty)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
    }
}

struct AddonLookupView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss
    @State private var address = ""
    @State private var client: IOSAddonClient?
    @State private var descriptor: AddonDescriptor?
    @State private var quality: String?
    @State private var matches: [AddonCandidate] = []
    @State private var foundForSongID: String?
    @State private var busy = false
    @State private var message: String?
    @State private var work: Task<Void, Never>?

    var body: some View {
        NavigationStack {
            Form {
                Section("Addon server") {
                    TextField("https://…", text: $address)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .keyboardType(.URL)
                        .onChange(of: address) { _ in
                            work?.cancel(); busy = false
                            client = nil; descriptor = nil; matches = []; message = nil
                        }
                    Button("Connect") { connect() }.disabled(busy || address.isEmpty)
                    Text("Only use an addon you trust. The current song's title and artist are sent to it. The address is kept only while this sheet is open.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                if let descriptor {
                    Section(descriptor.name) {
                        if !descriptor.qualityChoices.isEmpty {
                            Picker("Requested quality", selection: $quality) {
                                ForEach(descriptor.qualityChoices) { choice in
                                    Text(choice.name).tag(Optional(choice.id))
                                }
                            }
                            .onChange(of: quality) { _ in matches = []; foundForSongID = nil }
                            .disabled(busy || player.isAddonSwitching)
                        }
                        Button("Find current song") { search() }
                            .disabled(busy || player.isAddonSwitching || player.currentSong == nil || player.duration <= 0)
                        if player.duration <= 0 { Text("Wait for the song duration to load.").font(.caption) }
                    }
                }
                if busy || player.isAddonSwitching { ProgressView("Checking…") }
                if let message { Text(message).foregroundStyle(.secondary) }
                if !matches.isEmpty {
                    Section("Matching versions") {
                        ForEach(matches) { candidate in
                            Button {
                                choose(candidate)
                            } label: {
                                VStack(alignment: .leading) {
                                    Text(candidate.title)
                                    Text("\(candidate.artist) · \(candidate.quality)")
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                            }
                            .disabled(busy || player.isAddonSwitching || player.currentSong?.id != foundForSongID)
                        }
                        Text("Quality labels come from the addon and are not verified. Matching recordings can still differ.")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
                if let message = player.addonMessage { Text(message).foregroundStyle(.secondary) }
            }
            .navigationTitle("Addon quality")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .onDisappear { work?.cancel() }
            .onChange(of: player.currentSong?.id) { _ in
                work?.cancel(); busy = false; matches = []; foundForSongID = nil
            }
        }
    }

    private func connect() {
        work?.cancel(); busy = true; message = nil; matches = []
        let input = address
        work = Task {
            do {
                let candidate = try IOSAddonClient(address: input)
                let manifest = try await candidate.manifest()
                guard !Task.isCancelled else { return }
                client = candidate; descriptor = manifest
                quality = manifest.qualityChoices.first?.id
            } catch {
                guard !Task.isCancelled else { return }
                message = error.localizedDescription
            }
            busy = false
        }
    }

    private func search() {
        guard let client, let descriptor, let song = player.currentSong else { return }
        let length = player.duration
        work?.cancel(); busy = true; message = nil; matches = []
        work = Task {
            do {
                let found = try await client.search(song: song, duration: length, descriptor: descriptor, quality: quality)
                guard !Task.isCancelled, player.currentSong?.id == song.id else { return }
                matches = found; foundForSongID = song.id
                if found.isEmpty { message = "No exact title, artist and duration match was found." }
            } catch {
                guard !Task.isCancelled else { return }
                message = error.localizedDescription
            }
            busy = false
        }
    }

    private func choose(_ candidate: AddonCandidate) {
        guard let client, let descriptor, let id = foundForSongID, player.currentSong?.id == id else { return }
        work?.cancel(); busy = true; message = nil
        work = Task {
            do {
                let stream = try await client.stream(candidate: candidate, descriptor: descriptor, quality: quality)
                guard !Task.isCancelled, player.currentSong?.id == id else { return }
                await player.useAddonStream(stream, source: descriptor.name, expectedSongID: id)
            } catch {
                guard !Task.isCancelled else { return }
                message = error.localizedDescription
            }
            busy = false
        }
    }
}

struct SleepTimerView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss

    private var status: String {
        if player.sleepAfterCurrentTrack { return "Stops after the current song" }
        if player.sleepDeadline != nil {
            let seconds = player.sleepRemaining
            return String(format: "Time remaining: %d:%02d", seconds / 60, seconds % 60)
        }
        return "Off"
    }

    var body: some View {
        NavigationStack {
            List {
                Section("Current timer") { Text(status) }
                Section("Stop playback after") {
                    ForEach([5, 10, 15, 30, 45, 60, 90, 120], id: \.self) { minutes in
                        Button("\(minutes) minutes") { player.setSleepTimer(minutes: minutes) }
                    }
                    Button("End of current song") { player.stopAfterCurrentTrack() }
                        .disabled(player.currentSong == nil)
                }
                Section {
                    Button("Turn off timer", role: .destructive) { player.clearSleepTimer() }
                    Text("The system may delay a timed stop if the app is suspended. Timer is not restored after the app is terminated.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Sleep timer")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
    }
}

struct NowPlayingView: View {
    @EnvironmentObject private var player: PlayerManager
    @EnvironmentObject private var library: LocalLibrary
    @EnvironmentObject private var offline: OfflineStore
    @State private var showMixSettings = false
    @State private var showQueue = false
    @State private var showLyrics = false
    @State private var showSleepTimer = false
    @State private var showAddon = false
    @State private var artworkVisible = false
    @AppStorage("artwork.foregroundMotion.enabled") private var foregroundMotion = true
    @Environment(\.scenePhase) private var scenePhase

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        GeometryReader { geometry in
            let widePad = UIDevice.current.userInterfaceIdiom == .pad && geometry.size.width >= 850 && !dynamicTypeSize.isAccessibilitySize
            let artworkSize = widePad
                ? max(1, min(min(geometry.size.width * 0.43, geometry.size.height * 0.72), 600))
                : max(1, min(min(geometry.size.width - 48, geometry.size.height * 0.48), UIDevice.current.userInterfaceIdiom == .pad ? 520 : 320))
            ZStack {
                LinearGradient(colors: [Color.accentColor.opacity(0.16), Color(uiColor: .systemBackground), Color(uiColor: .secondarySystemBackground)],
                               startPoint: .topLeading, endPoint: .bottomTrailing)
                    .ignoresSafeArea()
                ScrollView {
                    Group {
                        if let song = player.currentSong {
                            if widePad {
                                HStack(alignment: .center, spacing: 48) {
                                    artwork(song: song, size: artworkSize)
                                    controls(song: song)
                                        .frame(maxWidth: 580)
                                }
                                .frame(maxWidth: .infinity)
                            } else {
                                VStack(spacing: 24) {
                                    artwork(song: song, size: artworkSize)
                                    controls(song: song)
                                        .frame(maxWidth: 600)
                                }
                                .frame(maxWidth: .infinity)
                            }
                        } else {
                            Text("Nothing playing yet. Search for a song to start.")
                                .foregroundStyle(.secondary)
                                .multilineTextAlignment(.center)
                        }
                    }
                    .padding(widePad ? 32 : 24)
                    .frame(maxWidth: .infinity, minHeight: geometry.size.height, alignment: .center)
                }
            }
        }
        .navigationTitle("Now Playing")
        .onAppear { artworkVisible = true; player.checkSleepTimer() }
        .onChange(of: scenePhase) { phase in
            if phase == .active { player.checkSleepTimer() }
        }
        .onDisappear { artworkVisible = false }
    }

    private func artwork(song: Song, size: CGFloat) -> some View {
        ZStack {
            if player.isVideoMode {
                VideoPlayer(player: player.videoPlayer)
                    .allowsHitTesting(false)
            } else {
                AsyncImage(url: song.thumbnailURL) { image in
                    image.resizable().aspectRatio(contentMode: .fit)
                } placeholder: {
                    Color.gray.opacity(0.3)
                }
                if foregroundMotion, let motionURL = player.motionArtworkURL {
                    MotionArtworkView(url: motionURL, playing: player.isPlaying && scenePhase == .active && artworkVisible)
                        .allowsHitTesting(false)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private func controls(song: Song) -> some View {
        VStack(spacing: 18) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(song.title).font(.title2.bold()).lineLimit(2)
                    Text(song.artist).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
                Button { library.toggleFavorite(song) } label: {
                    Image(systemName: library.isFavorite(song) ? "heart.fill" : "heart")
                        .font(.title2).frame(width: 44, height: 44)
                }
                .disabled(!library.canEdit)
                .accessibilityLabel(library.isFavorite(song) ? "移除本機收藏" : "加入本機收藏")
                playerOptions(song: song)
            }
            VStack(spacing: 2) {
                Slider(value: Binding(
                    get: { min(max(0, player.currentTime), player.duration > 0 ? player.duration : 1) },
                    set: { player.seek(to: $0) }
                ), in: 0...(player.duration > 0 ? player.duration : 1))
                .accessibilityLabel("播放進度")
                HStack {
                    Text(timeText(player.currentTime))
                    Spacer()
                    Text(timeText(player.duration))
                }.font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            }
            HStack {
                Button { player.shuffleUpcoming() } label: {
                    Image(systemName: "shuffle").frame(width: 44, height: 44)
                }
                .disabled(player.upcomingSongs.count < 2 || player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
                .accessibilityLabel("隨機排列接下來的佇列")
                Spacer()
                Button { player.previous() } label: { Image(systemName: "backward.end.fill") }
                    .accessibilityLabel("上一首")
                Spacer()
                Button { player.togglePlayPause() } label: {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        .font(.title).frame(width: 66, height: 66)
                        .background(Color.primary.opacity(0.12), in: Circle())
                }.accessibilityLabel(player.isPlaying ? "暫停" : "播放")
                Spacer()
                Button { player.next() } label: { Image(systemName: "forward.end.fill") }
                    .accessibilityLabel("下一首")
                Spacer()
                Button { player.cycleRepeatMode() } label: {
                    Image(systemName: player.repeatMode == .one ? "repeat.1" : "repeat")
                        .foregroundStyle(player.repeatMode == .off ? Color.secondary : Color.accentColor)
                        .frame(width: 44, height: 44)
                }
                .disabled(player.isSwitchingVideo || player.isAddonSwitching)
                .accessibilityLabel("重複播放：\(player.repeatMode.label)")
            }.font(.title2)
            HStack(spacing: 12) {
                Button { showLyrics = true } label: { Label("歌詞", systemImage: "text.quote") }
                Spacer()
                Button { showQueue = true } label: { Label("佇列", systemImage: "text.line.first.and.arrowtriangle.forward") }
            }.font(.subheadline)
            if player.playbackSpeed != 1 {
                Text("\(String(format: "%g×", player.playbackSpeed))：自動轉場暫停")
                    .font(.caption).foregroundStyle(.secondary)
            }
            if player.isLoading || player.isAddonSwitching { ProgressView("載入中…") }
            if let info = player.addonSourceInfo { Text("Addon: \(info)").font(.caption).foregroundStyle(.secondary) }
            if let message = player.videoMessage ?? player.addonMessage ?? player.errorMessage {
                Text(message).font(.caption).foregroundStyle(.secondary).multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity)
        .sheet(isPresented: $showLyrics) { LyricsView() }
        .sheet(isPresented: $showQueue) { PlaybackQueueView() }
        .sheet(isPresented: $showSleepTimer) { SleepTimerView() }
        .sheet(isPresented: $showAddon) { AddonLookupView() }
        .sheet(isPresented: $showMixSettings) { TransitionSettingsView() }
    }

    private func playerOptions(song: Song) -> some View {
        Menu {
            Button { player.enqueue(song, playNext: true) } label: {
                Label("接下來播放", systemImage: "text.insert")
            }.disabled(player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
            Button { player.enqueue(song, playNext: false) } label: {
                Label("加入佇列", systemImage: "text.badge.plus")
            }.disabled(player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
            if offline.localURL(for: song) == nil {
                Button { offline.download(song) } label: {
                    Label("下載供離線播放", systemImage: "arrow.down.circle")
                }.disabled(offline.activeSong != nil)
            } else {
                Label("已下載", systemImage: "checkmark.circle")
            }
            Button { library.toggleFavorite(song) } label: {
                Label(library.isFavorite(song) ? "移除收藏" : "加入收藏",
                      systemImage: library.isFavorite(song) ? "heart.slash" : "heart")
            }.disabled(!library.canEdit)
            if !library.playlists.isEmpty {
                Menu("加入本機歌單") {
                    ForEach(library.playlists) { playlist in
                        Button(playlist.name) { library.add(song, to: playlist.id) }
                            .disabled(!library.canEdit || playlist.songs.contains { $0.id == song.id })
                    }
                }
            }
            Divider()
            Button { showMixSettings = true } label: { Label("AutoMix／編輯轉場（實驗性）", systemImage: "slider.horizontal.3") }
            Button { showSleepTimer = true } label: { Label("睡眠定時器", systemImage: "moon.zzz") }
            Button { showAddon = true } label: { Label("Addon 音源", systemImage: "waveform.badge.magnifyingglass") }
                .disabled(player.isLoading || player.isMixing || player.isSwitchingVideo || player.isAddonSwitching)
            Button { player.toggleVideoMode() } label: {
                Label(player.isVideoMode ? "切換至音訊" : "顯示影片", systemImage: player.isVideoMode ? "music.note" : "video")
            }.disabled(player.isLoading || player.isSwitchingVideo || player.isMixing || player.isAddonSwitching)
            Menu("播放速度") {
                ForEach([Float(0.5), 0.75, 1, 1.25, 1.5, 2], id: \.self) { speed in
                    Button { player.setPlaybackSpeed(speed) } label: {
                        if speed == player.playbackSpeed { Label(String(format: "%g×", speed), systemImage: "checkmark") }
                        else { Text(String(format: "%g×", speed)) }
                    }
                }
            }.disabled(player.isSwitchingVideo || player.isAddonSwitching)
            Menu("變速時的音高") {
                Button { player.setPitchFollowsSpeed(false) } label: {
                    if !player.pitchFollowsSpeed { Label("保持音高", systemImage: "checkmark") } else { Text("保持音高") }
                }
                Button { player.setPitchFollowsSpeed(true) } label: {
                    if player.pitchFollowsSpeed { Label("音高隨速度變化", systemImage: "checkmark") } else { Text("音高隨速度變化") }
                }
            }.disabled(player.isSwitchingVideo || player.isAddonSwitching)
            if player.addonSourceInfo != nil {
                Button("回到 YouTube 音源（重新播放）") { player.restoreYouTubeStream() }
            }
        } label: {
            Image(systemName: "ellipsis").frame(width: 44, height: 44)
        }
        .accessibilityLabel("歌曲與播放選項")
    }

    private func timeText(_ seconds: Double) -> String {
        guard seconds.isFinite, seconds >= 0, seconds < 864_000 else { return "0:00" }
        let total = Int(seconds)
        if total >= 3600 { return String(format: "%d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60) }
        return String(format: "%d:%02d", total / 60, total % 60)
    }

}


/// Per-pair volume crossfade settings; curves are not audio waveforms.
struct TransitionSettingsView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var preview = TransitionPreview()
    @State private var enabled = false
    @State private var seconds = 6.0
    @State private var curve: PlayerManager.FadeCurve = .smooth
    @State private var currentID: String?
    @State private var nextID: String?
    @State private var outgoingCue: Double?
    @State private var incomingCue: Double?
    @State private var beatSync = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    Toggle("Enable crossfade", isOn: $enabled)
                    Text("Settings are saved for this pair of songs. Existing global settings are used for other pairs.")
                        .font(.caption).foregroundStyle(.secondary)

                    transitionTrack(player.currentSong, label: "CURRENT TRACK", symbol: "arrow.up.right")
                    WaveformPreview(song: player.currentSong, tail: true, color: .orange,
                                    position: $outgoingCue,
                                    defaultPosition: max(0, 1 - seconds / max(0.25, min(12, player.duration > 0 ? player.duration : 12))),
                                    editable: enabled)
                    Text("Drag the marker to choose where the transition starts.")
                        .font(.caption).foregroundStyle(.secondary)
                    transitionTrack(player.nextSong, label: "NEXT TRACK", symbol: "arrow.down.right")
                    WaveformPreview(song: player.nextSong, tail: false, color: .cyan,
                                    position: $incomingCue, defaultPosition: 0, editable: enabled)
                    Text("Drag the marker to choose where the next song starts.")
                        .font(.caption).foregroundStyle(.secondary)
                    Button("Reset cue points") { outgoingCue = nil; incomingCue = nil }
                        .font(.caption).disabled(!enabled)
                    Text("Volume curve").font(.headline)
                    TransitionCurveDiagram(curve: curve, enabled: enabled)
                        .frame(height: 180)
                        .accessibilityLabel("Volume curve diagram. Current track fades out; next track fades in.")
                    HStack {
                        Label("Current", systemImage: "circle.fill").foregroundStyle(.orange)
                        Spacer()
                        Label("Next", systemImage: "circle.fill").foregroundStyle(.cyan)
                    }
                    .font(.caption)
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Transition style").font(.headline)
                        Picker("Transition style", selection: $curve) {
                            ForEach(PlayerManager.FadeCurve.allCases) { item in
                                Text(item.label).tag(item)
                            }
                        }
                        .pickerStyle(.segmented)
                        .disabled(!enabled)
                        Text(curve == .smooth ? "Equal-power blend" : "Linear volume fade")
                            .font(.caption).foregroundStyle(.secondary)
                    }

                    VStack(alignment: .leading, spacing: 8) {
                        Toggle("Automatic BPM sync (experimental)", isOn: $beatSync)
                            .disabled(!enabled)
                        Text("Attempts to analyze both full tracks (up to 10 minutes each), estimate beats and energy changes, and adjust the next track’s speed. Manual cue points take precedence. If analysis or seeking fails, normal playback is used. This can consume data and battery.")
                            .font(.caption).foregroundStyle(.secondary)
                        Text(player.beatSyncStatus).font(.caption).foregroundStyle(.secondary)
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("Duration").font(.headline)
                            Spacer()
                            Text("\(Int(seconds)) seconds").monospacedDigit()
                        }
                        Slider(value: $seconds, in: 2...12, step: 1).disabled(!enabled)
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Button {
                                if preview.preparing || preview.playing { preview.stop(message: "試聽已停止；原播放仍暫停。") }
                                else if let current = player.currentSong, let next = player.nextSong {
                                    preview.start(owner: player, current: current, next: next, seconds: seconds,
                                                  curve: curve, outgoingCue: outgoingCue, incomingCue: incomingCue)
                                }
                            } label: {
                                Label(preview.preparing || preview.playing ? "停止試聽" : "試聽轉場", systemImage: preview.preparing || preview.playing ? "stop.fill" : "headphones")
                            }
                            .disabled(!enabled || player.currentSong == nil || player.nextSong == nil ||
                                      player.isLoading || player.isSwitchingVideo || player.isAddonSwitching || player.addonSourceInfo != nil)
                            if preview.preparing { ProgressView() }
                        }
                        if preview.playing { ProgressView(value: preview.progress) }
                        if let message = preview.message { Text(message).font(.caption).foregroundStyle(.secondary) }
                        Text("試聽會暫停原播放並以 1× 測試手動接點與音量曲線，不包含自動 BPM 對拍或效果；結束後請自行恢復播放。Addon 來源暫不支援試聽。")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    Text("Waveforms show up to 12 seconds of audio when decoding is supported. The fade may be shortened if the current song ends. BPM matching is experimental; EQ and effects are not available yet. If the next track is not ready or seeking fails, normal playback is used.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                .frame(maxWidth: 600)
                .padding()
                .frame(maxWidth: .infinity)
            }
            .navigationTitle("Edit transition")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        if let currentID, let nextID {
                            player.saveMix(enabled: enabled, seconds: seconds, curve: curve, outgoingCue: outgoingCue, incomingCue: incomingCue, beatSync: beatSync, currentID: currentID, nextID: nextID)
                            dismiss()
                        }
                    }
                    .disabled(currentID == nil || nextID == nil || player.currentSong?.id != currentID || player.nextSong?.id != nextID)
                }
            }
            .onDisappear { preview.stop() }
            .onChange(of: player.currentSong?.id) { _ in preview.stop() }
            .onChange(of: player.nextSong?.id) { _ in preview.stop() }
            .onChange(of: player.isPlaying) { playing in if playing { preview.stop() } }
            .onChange(of: scenePhase) { phase in if phase != .active { preview.stop() } }
            .onChange(of: enabled) { _ in if preview.playing || preview.preparing { preview.stop() } }
            .onChange(of: seconds) { _ in if preview.playing || preview.preparing { preview.stop() } }
            .onChange(of: curve) { _ in if preview.playing || preview.preparing { preview.stop() } }
            .onChange(of: outgoingCue) { _ in if preview.playing || preview.preparing { preview.stop() } }
            .onChange(of: incomingCue) { _ in if preview.playing || preview.preparing { preview.stop() } }
            .onAppear {
                currentID = player.currentSong?.id
                nextID = player.nextSong?.id
                enabled = player.mixEnabled
                seconds = player.mixSeconds
                curve = player.mixCurve
                outgoingCue = player.outgoingCue
                incomingCue = player.incomingCue
                beatSync = player.beatSyncEnabled
            }
        }
    }

    private func transitionTrack(_ song: Song?, label: String, symbol: String) -> some View {
        HStack(spacing: 12) {
            AsyncImage(url: song?.thumbnailURL) { image in
                image.resizable().aspectRatio(contentMode: .fit)
            } placeholder: {
                Image(systemName: "music.note").foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(Color.secondary.opacity(0.12))
            }
            .frame(width: 54, height: 54)
            .clipShape(RoundedRectangle(cornerRadius: 8))
            VStack(alignment: .leading, spacing: 3) {
                Text(label).font(.caption2).foregroundStyle(.secondary)
                Text(song?.title ?? "No track selected").font(.subheadline.weight(.semibold)).lineLimit(1)
                if let song { Text(song.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
            }
            Spacer(minLength: 0)
            Image(systemName: symbol).foregroundStyle(.secondary)
        }
    }
}

/// Illustrates the exact two volume curves used by PlayerManager.tick.
struct TransitionCurveDiagram: View {
    let curve: PlayerManager.FadeCurve
    let enabled: Bool

    var body: some View {
        Canvas { context, size in
            let inset: CGFloat = 16
            let width = max(0, size.width - 2 * inset)
            let height = max(0, size.height - 2 * inset)
            var grid = Path()
            for index in 0...4 {
                let x = inset + width * CGFloat(index) / 4
                grid.move(to: CGPoint(x: x, y: inset))
                grid.addLine(to: CGPoint(x: x, y: inset + height))
                let y = inset + height * CGFloat(index) / 4
                grid.move(to: CGPoint(x: inset, y: y))
                grid.addLine(to: CGPoint(x: inset + width, y: y))
            }
            context.stroke(grid, with: .color(.secondary.opacity(0.25)), lineWidth: 1)
            for incoming in [false, true] {
                var path = Path()
                for index in 0...100 {
                    let t = Double(index) / 100
                    let value: Double
                    if curve == .smooth {
                        value = incoming ? sin(t * .pi / 2) : cos(t * .pi / 2)
                    } else {
                        value = incoming ? t : 1 - t
                    }
                    let point = CGPoint(x: inset + width * CGFloat(t), y: inset + height * CGFloat(1 - value))
                    if index == 0 { path.move(to: point) } else { path.addLine(to: point) }
                }
                context.stroke(path, with: .color(incoming ? .cyan : .orange), lineWidth: 3)
            }
        }
        .background(Color.secondary.opacity(0.1), in: RoundedRectangle(cornerRadius: 14))
        .opacity(enabled ? 1 : 0.45)
    }
}


/// Waveform extraction may fail for protected or non-seekable streams.
struct WaveformPreview: View {
    @EnvironmentObject private var player: PlayerManager
    let song: Song?
    let tail: Bool
    let color: Color
    @Binding var position: Double?
    let defaultPosition: Double
    let editable: Bool
    @State private var peaks: [Float] = []
    @State private var loading = false
    @State private var unavailable = false

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 10).fill(Color.secondary.opacity(0.1))
            if loading {
                ProgressView("Analyzing audio…").font(.caption)
            } else if unavailable || song == nil {
                Text(song == nil ? "No track" : "Waveform unavailable for this stream")
                    .font(.caption).foregroundStyle(.secondary)
                    .multilineTextAlignment(.center).padding(8)
            } else {
                Canvas { context, size in
                    guard !peaks.isEmpty else { return }
                    let step = size.width / CGFloat(peaks.count)
                    for (index, peak) in peaks.enumerated() {
                        let height = max(1, CGFloat(peak) * (size.height - 8))
                        let x = CGFloat(index) * step + step / 2
                        var line = Path()
                        line.move(to: CGPoint(x: x, y: (size.height - height) / 2))
                        line.addLine(to: CGPoint(x: x, y: (size.height + height) / 2))
                        context.stroke(line, with: .color(color), lineWidth: max(1, step * 0.7))
                    }
                }
                .overlay {
                    GeometryReader { geometry in
                        let x = min(max(0, CGFloat(position ?? defaultPosition)), 1) * geometry.size.width
                        Rectangle().fill(Color.green).frame(width: 3)
                            .position(x: x, y: geometry.size.height / 2)
                    }
                    .allowsHitTesting(false)
                }
                .overlay {
                    GeometryReader { geometry in
                        Color.clear.contentShape(Rectangle())
                            .gesture(DragGesture(minimumDistance: 0).onChanged { value in
                                guard editable, geometry.size.width > 0 else { return }
                                position = min(1, max(0, Double(value.location.x / geometry.size.width)))
                            })
                    }
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(tail ? "Current song transition start" : "Next song start")
                .accessibilityValue("\(Int((position ?? defaultPosition) * 100)) percent")
                .accessibilityAdjustableAction { direction in
                    guard editable else { return }
                    let current = position ?? defaultPosition
                    switch direction {
                    case .increment: position = min(1, current + 0.05)
                    case .decrement: position = max(0, current - 0.05)
                    @unknown default: break
                    }
                }
            }
        }
        .frame(height: 74)
        .task(id: song?.id) {
            peaks = []
            unavailable = false
            guard let song else { loading = false; return }
            loading = true
            do {
                let url = try await player.audioURL(for: song)
                let values = try await WaveformAnalyzer.analyze(url: url, tail: tail)
                try Task.checkCancellation()
                peaks = values
                loading = false
            } catch is CancellationError {
                // A new task will reset the view for the new song.
            } catch {
                if !Task.isCancelled { unavailable = true; loading = false }
            }
        }
    }
}


/// Silent foreground-only looping artwork. AVPlayerLayer starts transparent,
/// allowing the still image underneath to remain when a stream fails.
struct MotionArtworkView: UIViewRepresentable {
    let url: URL
    let playing: Bool

    func makeUIView(context: Context) -> ArtworkVideoSurface {
        let view = ArtworkVideoSurface()
        view.configure(url: url)
        view.setPlaying(playing)
        return view
    }
    func updateUIView(_ view: ArtworkVideoSurface, context: Context) {
        view.configure(url: url)
        view.setPlaying(playing)
    }
    static func dismantleUIView(_ view: ArtworkVideoSurface, coordinator: ()) { view.stop() }
}

final class ArtworkVideoSurface: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    private var videoLayer: AVPlayerLayer { layer as! AVPlayerLayer }
    private var player: AVQueuePlayer?
    private var looper: AVPlayerLooper?
    private var currentURL: URL?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = .clear
        videoLayer.videoGravity = .resizeAspect
        videoLayer.backgroundColor = UIColor.clear.cgColor
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) is not supported") }

    func configure(url: URL) {
        guard currentURL != url else { return }
        stop()
        currentURL = url
        let queue = AVQueuePlayer()
        queue.isMuted = true
        let item = AVPlayerItem(url: url)
        player = queue
        looper = AVPlayerLooper(player: queue, templateItem: item)
        videoLayer.player = queue
    }
    func setPlaying(_ playing: Bool) { if playing { player?.play() } else { player?.pause() } }
    func stop() {
        player?.pause()
        looper?.disableLooping()
        looper = nil
        videoLayer.player = nil
        player = nil
        currentURL = nil
    }
}

// LRCLIB provides line timing, not the word/syllable timing of Android's
// richer providers. Request only after the listener opens the lyrics sheet.
private struct LyricsRecord: Decodable {
    let trackName: String
    let artistName: String
    let duration: Double?
    let instrumental: Bool?
    let plainLyrics: String?
    let syncedLyrics: String?
}

private struct TimedLyric {
    let time: Double
    let text: String
}

private enum LocalLyrics {
    static func lookup(song: Song, duration: Double) async throws -> LyricsRecord? {
        var parts = URLComponents(string: "https://lrclib.net/api/search")!
        parts.queryItems = [URLQueryItem(name: "track_name", value: song.title),
                            URLQueryItem(name: "artist_name", value: song.artist)]
        guard let url = parts.url else { return nil }
        var request = URLRequest(url: url)
        request.setValue("BitChord iOS (https://github.com/ijryb2ns2/BitChord)", forHTTPHeaderField: "User-Agent")
        request.timeoutInterval = 15
        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        let records = try JSONDecoder().decode([LyricsRecord].self, from: data)
        func normalized(_ text: String) -> String {
            text.folding(options: [.caseInsensitive, .diacriticInsensitive], locale: Locale(identifier: "en_US_POSIX"))
                .components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }.joined(separator: " ")
        }
        // Avoid presenting a cover or different title as the requested song.
        let matching = records.filter {
            normalized($0.trackName) == normalized(song.title) &&
            normalized($0.artistName) == normalized(song.artist) &&
            (duration <= 0 || $0.duration == nil || abs(($0.duration ?? 0) - duration) <= 10)
        }
        return matching.sorted {
            let leftSynced = !($0.syncedLyrics ?? "").isEmpty
            let rightSynced = !($1.syncedLyrics ?? "").isEmpty
            if leftSynced != rightSynced { return leftSynced }
            guard duration > 0 else { return false }
            return abs(($0.duration ?? duration) - duration) < abs(($1.duration ?? duration) - duration)
        }.first { $0.instrumental == true || !($0.syncedLyrics ?? "").isEmpty || !($0.plainLyrics ?? "").isEmpty }
    }

    static func parse(_ lrc: String) -> [TimedLyric] {
        guard let pattern = try? NSRegularExpression(pattern: #"\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]"#) else { return [] }
        var lines: [TimedLyric] = []
        for raw in lrc.components(separatedBy: .newlines) {
            let ns = raw as NSString
            let matches = pattern.matches(in: raw, range: NSRange(location: 0, length: ns.length))
            guard let first = matches.first, first.range.location == 0 else { continue }
            var stamps: [NSTextCheckingResult] = []
            var end = 0
            for match in matches {
                let between = ns.substring(with: NSRange(location: end, length: match.range.location - end))
                guard between.trimmingCharacters(in: .whitespaces).isEmpty else { break }
                stamps.append(match)
                end = NSMaxRange(match.range)
            }
            let text = ns.substring(from: end).trimmingCharacters(in: .whitespacesAndNewlines)
            for stamp in stamps {
                guard let minutes = Double(ns.substring(with: stamp.range(at: 1))),
                      let seconds = Double(ns.substring(with: stamp.range(at: 2))), seconds < 60 else { continue }
                let fractionRange = stamp.range(at: 3)
                let fraction: Double
                if fractionRange.location != NSNotFound {
                    let digits = ns.substring(with: fractionRange)
                    fraction = (Double(digits) ?? 0) / pow(10, Double(digits.count))
                } else { fraction = 0 }
                lines.append(TimedLyric(time: minutes * 60 + seconds + fraction, text: text))
            }
        }
        return lines.sorted { $0.time < $1.time }
    }
}

// Like Android, translate on demand using Google's unofficial endpoint.
// Translate distinct lines independently so a reordered/removed separator can
// never attach one lyric's translation to another lyric's timestamp.
private enum TraditionalChineseLyrics {
    private static let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 8
        configuration.timeoutIntervalForResource = 12
        configuration.waitsForConnectivity = false
        return URLSession(configuration: configuration)
    }()

    static func translateLine(_ text: String) async throws -> String {
        let fields = [("client", "dict-chrome-ex"), ("sl", "auto"),
                      ("tl", "zh-TW"), ("dt", "t"), ("q", text)]
        let allowed = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
        let body = fields.map { key, value in
            "\(key)=\(value.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")"
        }.joined(separator: "&")
        var request = URLRequest(url: URL(string: "https://translate.googleapis.com/translate_a/single")!)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.setValue("BitChord iOS", forHTTPHeaderField: "User-Agent")
        request.httpBody = body.data(using: .utf8)
        request.timeoutInterval = 8
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode),
              let root = try JSONSerialization.jsonObject(with: data) as? [Any],
              let chunks = root.first as? [Any] else { throw URLError(.badServerResponse) }
        let result = chunks.compactMap { ($0 as? [Any])?.first as? String }.joined()
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !result.isEmpty else { throw URLError(.cannotParseResponse) }
        return result
    }

    @MainActor
    static func translate(_ lines: [String], cached: [String: String],
                          onProgress: ([String: String]) -> Void) async -> [String: String] {
        var unique: [String] = []
        var seen = Set<String>()
        for line in lines where !line.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if cached[line] == nil && seen.insert(line).inserted { unique.append(line) }
        }
        var answers = cached
        var failedBatches = 0
        let deadline = Date().addingTimeInterval(45)
        // Limit work on a blocked connection. Individual lines appear as they
        // arrive; a retry only requests lines that did not already succeed.
        for start in stride(from: 0, to: unique.count, by: 3) {
            if Task.isCancelled || Date() >= deadline || failedBatches >= 2 { break }
            let batch = Array(unique[start..<min(start + 3, unique.count)])
            var successes = 0
            await withTaskGroup(of: (String, String?).self) { group in
                for line in batch {
                    group.addTask { (line, try? await translateLine(line)) }
                }
                for await (line, result) in group {
                    guard !Task.isCancelled else { continue }
                    if let result {
                        answers[line] = result
                        successes += 1
                        onProgress(answers)
                    }
                }
            }
            failedBatches = successes == 0 ? failedBatches + 1 : 0
        }
        return answers
    }
}

private struct LyricsView: View {
    @EnvironmentObject private var player: PlayerManager
    @Environment(\.dismiss) private var dismiss
    @State private var record: LyricsRecord?
    @State private var lines: [TimedLyric] = []
    @State private var loading = false
    @State private var message: String?
    @AppStorage("lyrics.translation.enabled") private var translationEnabled = true
    @State private var translationRevision = 0
    @State private var lyricsRevision = 0
    @State private var translationCache: [String: String] = [:]
    @State private var translatedLines: [String?] = []
    @State private var translating = false
    @State private var translationMessage: String?

    private var sourceLines: [String] {
        if !lines.isEmpty { return lines.map { $0.text } }
        return (record?.plainLyrics ?? "").components(separatedBy: .newlines)
    }
    private func translation(at index: Int) -> String? {
        guard translationEnabled, translatedLines.indices.contains(index) else { return nil }
        return translatedLines[index]
    }

    private var activeIndex: Int? {
        lines.indices.last { lines[$0].time <= player.currentTime }
    }

    var body: some View {
        NavigationStack {
            Group {
                if loading {
                    ProgressView("Loading lyrics…")
                } else if let message {
                    Text(message).foregroundStyle(.secondary).padding()
                } else if !lines.isEmpty {
                    ScrollViewReader { proxy in
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 20) {
                                ForEach(lines.indices, id: \.self) { index in
                                    Button { player.seek(to: lines[index].time) } label: {
                                        VStack(alignment: .leading, spacing: 6) {
                                            Text(lines[index].text.isEmpty ? "♪" : lines[index].text)
                                                .font(.title3.weight(index == activeIndex ? .bold : .regular))
                                            if let translated = translation(at: index) {
                                                Text(translated).font(.subheadline)
                                            }
                                        }
                                        .foregroundStyle(index == activeIndex ? Color.primary : Color.secondary)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                    }
                                    .buttonStyle(.plain)
                                    .id(index)
                                }
                            }.padding()
                        }
                        .onChange(of: activeIndex) { index in
                            if let index { withAnimation { proxy.scrollTo(index, anchor: .center) } }
                        }
                        .onAppear {
                            if let index = activeIndex { proxy.scrollTo(index, anchor: .center) }
                        }
                    }
                } else if let text = record?.plainLyrics, !text.isEmpty {
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 14) {
                            ForEach(sourceLines.indices, id: \.self) { index in
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(sourceLines[index].isEmpty ? " " : sourceLines[index])
                                    if let translated = translation(at: index) {
                                        Text(translated).font(.subheadline).foregroundStyle(.secondary)
                                    }
                                }.frame(maxWidth: .infinity, alignment: .leading)
                            }
                        }.padding()
                    }
                } else {
                    Text("No lyrics found.").foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Lyrics · LRCLIB")
            .safeAreaInset(edge: .bottom) {
                VStack(spacing: 3) {
                    if translating { Text("Translating to Traditional Chinese…") }
                    if let translationMessage {
                        Text(translationMessage)
                        if translationEnabled && !translating {
                            Button("重試未翻譯的歌詞") { translationRevision += 1 }
                        }
                    }
                    if message != nil && !loading {
                        Button("重新載入歌詞") { lyricsRevision += 1 }
                    }
                    Text("Lyrics sent to Google Translate when translation is on.")
                }
                .font(.caption).foregroundStyle(.secondary)
                .multilineTextAlignment(.center).padding(8)
                .frame(maxWidth: .infinity).background(.regularMaterial)
            }
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button(translationEnabled ? "翻譯：開" : "翻譯：關") {
                        translationEnabled.toggle()
                    }
                }
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
            .task(id: "\(player.currentSong?.id ?? "")-\(lyricsRevision)") {
                record = nil
                lines = []
                translatedLines = []
                translationCache = [:]
                translationMessage = nil
                translationRevision += 1
                message = nil
                loading = false
                guard let song = player.currentSong else { return }
                loading = true
                do {
                    let result = try await LocalLyrics.lookup(song: song, duration: player.duration)
                    guard !Task.isCancelled, player.currentSong?.id == song.id else { return }
                    record = result
                    if result == nil { message = "No matching lyrics found. Try again later." }
                    lines = LocalLyrics.parse(result?.syncedLyrics ?? "")
                    translationRevision += 1
                    if result?.instrumental == true && lines.isEmpty && (result?.plainLyrics ?? "").isEmpty {
                        message = "This track is marked instrumental."
                    }
                } catch {
                    guard !Task.isCancelled, player.currentSong?.id == song.id else { return }
                    message = "Lyrics could not be loaded. Check your connection and try again."
                }
                loading = false
            }
            .onChange(of: translationEnabled) { _ in translationRevision += 1 }
            .task(id: translationRevision) {
                translating = false
                translationMessage = nil
                guard translationEnabled, record != nil else { return }
                let input = sourceLines
                guard input.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) else { return }
                translatedLines = input.map { translationCache[$0] }
                translating = true
                let answers = await TraditionalChineseLyrics.translate(input, cached: translationCache) { progress in
                    guard !Task.isCancelled else { return }
                    translationCache = progress
                    translatedLines = input.map { progress[$0] }
                }
                guard !Task.isCancelled else { return }
                translationCache = answers
                translatedLines = input.map { answers[$0] }
                translating = false
                if input.contains(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && answers[$0] == nil }) {
                    translationMessage = "部分歌詞翻譯未完成，原文仍可使用。"
                }
            }
        }
    }
}
