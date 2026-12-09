import SwiftUI
import AVFoundation
import UserNotifications
import Lottie
import Aptabase

/// RingingView – iOS-Äquivalent zur Android RingingActivity
/// Wird angezeigt wenn die Notification geöffnet wird oder per App-Link
struct RingingView: View {
    let memberId: String
    let memberName: String
    var isGreetingOnly: Bool = false
    @State private var snoozeCount: Int = 0
    var onStop: () -> Void
    var onSnooze: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isAnimating = false
    @State private var randomMessage: String = ""

    // Dynamic Type: Button-Höhe skaliert mit Systemschriftgröße
    @ScaledMetric(relativeTo: .headline) private var buttonHeight: CGFloat = 56

    private var snoozeMaxReached: Bool {
        snoozeCount >= SnoozeController.maxSnoozeCount
    }

    var body: some View {
        ZStack {
            // Gradient: Dunkellila → Warm Peach
            LinearGradient(
                colors: [Color.ringingPurpleDark, Color.ringingPurpleMed, Color.ringingPeach],
                startPoint: .top, endPoint: .bottom
            )
            .ignoresSafeArea()

            VStack(spacing: 0) {
                Spacer().frame(height: 56)

                // Panda / Lottie Animation
                LottieView(animation: .named("wakeup"))
                    .playing(loopMode: reduceMotion ? .playOnce : .loop)
                    .frame(width: 250, height: 250)

                Spacer().frame(height: 40)

                // Texte
                VStack(spacing: 12) {
                    Text(L.ringingWakeUp(memberName))
                        .font(.title.weight(.black))
                        .foregroundStyle(.white)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 28)

                    Text(randomMessage)
                        .font(.body)
                        .foregroundStyle(Color.white.opacity(0.85))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 28)
                }

                Spacer()

                // Buttons (1:1 Parität mit Android: Snooze oben, Stop unten)
                VStack(spacing: 16) {
                    if isGreetingOnly {
                        // OK Button
                        Button(action: {
                            onStop()
                        }) {
                            HStack(spacing: 10) {
                                Image(systemName: "checkmark.circle.fill")
                                    .font(.title3)
                                Text(L.okButton)
                                    .font(.headline).fontWeight(.bold)
                            }
                            .foregroundStyle(Color.ringingPurpleDark)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: buttonHeight)
                            .background(Color.white.opacity(0.92))
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                        }
                        .buttonStyle(BounceButtonStyle())
                        .accessibilityLabel(L.s("accessibility_alarm_ok"))
                    } else {
                        // Snooze – Dunkler Kontrast-Scrim (>= 7:1 WCAG AA/AAA über RingingPeach)
                        Button(action: {
                            #if DEBUG
                            print("[RingingView] Snooze tapped! snoozeCount=\(snoozeCount), maxSnooze=\(SnoozeController.maxSnoozeCount)")
                            #endif
                            Aptabase.shared.trackEvent("alarm_snoozed", with: ["snooze_count": snoozeCount + 1])
                            AlarmService.shared.stopAlarm()
                            onSnooze()
                        }) {
                            HStack(spacing: 10) {
                                Image(systemName: "zzz")
                                    .font(.title3)
                                Text(snoozeMaxReached ? L.snoozeMaxReached : L.snoozeCounter(snoozeCount + 1, SnoozeController.maxSnoozeCount))
                                    .font(.headline).fontWeight(.semibold)
                            }
                            .foregroundStyle(.white)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: buttonHeight)
                            .background(Color.ringingPurpleDark.opacity(snoozeMaxReached ? 0.50 : 0.76))
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                            .overlay(
                                RoundedRectangle(cornerRadius: 12)
                                    .stroke(Color.white.opacity(snoozeMaxReached ? 0.25 : 0.45), lineWidth: 1)
                            )
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(snoozeMaxReached)
                        .opacity(snoozeMaxReached ? 0.75 : 1.0)
                        .accessibilityLabel(snoozeMaxReached ? L.snoozeMaxReached : L.s("accessibility_alarm_snooze"))
                        .accessibilityHint(L.s("accessibility_alarm_snooze_hint"))

                        // Stop – Solid
                        Button(action: {
                            Aptabase.shared.trackEvent("alarm_dismissed")
                            AlarmService.shared.stopAlarm()
                            onStop()
                        }) {
                            HStack(spacing: 10) {
                                Image(systemName: "alarm")
                                    .font(.title3)
                                Text(L.ringingStop)
                                    .font(.headline).fontWeight(.bold)
                            }
                            .foregroundStyle(Color.ringingPurpleDark)
                            .frame(maxWidth: .infinity)
                            .frame(minHeight: buttonHeight)
                            .background(Color.white.opacity(0.92))
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                        }
                        .buttonStyle(BounceButtonStyle())
                        .accessibilityLabel(L.s("accessibility_alarm_stop"))
                        .accessibilityHint(L.s("accessibility_alarm_stop_hint"))
                    }
                }
                .padding(.horizontal, 28)
                .padding(.bottom, 48)
                .safeAreaPadding(.bottom)
            }
        }
        .onAppear {
            if !isGreetingOnly {
                Aptabase.shared.trackEvent("alarm_triggered")
            }
            let messages = L.ringingMessagesArray.components(separatedBy: "||")
            randomMessage = messages.randomElement() ?? "☀️"
            
            snoozeCount = SnoozeController.shared.snoozeCount
        }
        .task {
            // 10-Minuten-Auto-Timeout wie Android RingingActivity
            guard !isGreetingOnly else { return }
            try? await Task.sleep(nanoseconds: 10 * 60 * 1_000_000_000)
            guard !Task.isCancelled else { return }
            AlarmService.shared.stopAlarm()
            onStop()
        }
        .statusBarHidden(true)
    }
}
