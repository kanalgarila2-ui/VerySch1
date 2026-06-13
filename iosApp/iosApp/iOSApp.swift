import SwiftUI
import shared

@main
struct iOSApp: App {
    
    @StateObject private var appState = AppState()
    
    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(appState)
                .preferredColorScheme(appState.isDark ? .dark : .light)
        }
    }
}

/// Глобальное состояние iOS приложения
class AppState: ObservableObject {
    @Published var isDark: Bool = true
    
    // SharedViewModel — единственный источник правды
    let viewModel: SharedViewModel
    
    init() {
        // Читаем конфигурацию из GoogleService-Info.plist
        let projectId = Bundle.main.infoDictionary?["FIREBASE_PROJECT_ID"] as? String ?? ""
        let apiKey    = Bundle.main.infoDictionary?["FIREBASE_API_KEY"] as? String ?? ""
        
        let settings = PrefsRepository(settings: NSUserDefaultsSettings())
        let repo     = IosFirebaseDataSource(projectId: projectId, apiKey: apiKey)
        
        viewModel = SharedViewModel(repo: repo, prefs: settings)
    }
}

/// Обёртка над NSUserDefaults для multiplatform-settings
class NSUserDefaultsSettings: Settings {
    private let defaults = UserDefaults.standard
    
    func getBoolean(key: String, defaultValue: Bool) -> Bool {
        defaults.object(forKey: key) != nil ? defaults.bool(forKey: key) : defaultValue
    }
    func putBoolean(key: String, value: Bool) { defaults.set(value, forKey: key) }
    func getString(key: String, defaultValue: String) -> String {
        defaults.string(forKey: key) ?? defaultValue
    }
    func putString(key: String, value: String) { defaults.set(value, forKey: key) }
    func getLong(key: String, defaultValue: Int64) -> Int64 {
        Int64(defaults.integer(forKey: key))
    }
    func putLong(key: String, value: Int64) { defaults.set(value, forKey: key) }
    func getInt(key: String, defaultValue: Int32) -> Int32 {
        Int32(defaults.integer(forKey: key))
    }
    func putInt(key: String, value: Int32) { defaults.set(value, forKey: key) }
    func getDouble(key: String, defaultValue: Double) -> Double {
        defaults.object(forKey: key) != nil ? defaults.double(forKey: key) : defaultValue
    }
    func putDouble(key: String, value: Double) { defaults.set(value, forKey: key) }
    func hasKey(key: String) -> Bool { defaults.object(forKey: key) != nil }
    func remove(key: String) { defaults.removeObject(forKey: key) }
    func clear() { defaults.dictionaryRepresentation().keys.forEach { defaults.removeObject(forKey: $0) } }
    func keys() -> Set<String> { Set(defaults.dictionaryRepresentation().keys) }
}
