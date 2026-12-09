import SwiftUI

struct LoadingView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isAnimating = false

    var body: some View {
        ZStack {
            Color("LaunchBackground")
                .ignoresSafeArea()

            Image("LaunchLogo")
                .resizable()
                .scaledToFit()
                .frame(width: 150, height: 150)
                .scaleEffect(!reduceMotion && isAnimating ? 1.05 : 1.0)
                .opacity(!reduceMotion && isAnimating ? 1.0 : 0.92)
                .animation(reduceMotion ? nil : .easeInOut(duration: 1.0).repeatForever(autoreverses: true), value: isAnimating)
        }
        .onAppear {
            guard !reduceMotion else { return }
            isAnimating = true
        }
    }
}
