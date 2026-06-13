import SwiftUI
import shared

/// Главный экран iOS приложения
/// Использует Compose Multiplatform через UIKit interop
struct ContentView: View {
    @EnvironmentObject var appState: AppState
    
    var body: some View {
        ComposeView(viewModel: appState.viewModel)
            .ignoresSafeArea(.keyboard)
            .ignoresSafeArea(.container, edges: .top)
    }
}

/// Обёртка для Compose UI в SwiftUI
struct ComposeView: UIViewControllerRepresentable {
    let viewModel: SharedViewModel
    
    func makeUIViewController(context: Context) -> UIViewController {
        // MainViewControllerKt — генерируется Compose Multiplatform
        MainViewControllerKt.MainViewController(viewModel: viewModel)
    }
    
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
