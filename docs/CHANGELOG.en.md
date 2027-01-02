# Changelog (English)

*[🇩🇪 Deutsche Version](CHANGELOG.md)*

## 2.3.15 – 2027-01-02
• Startup Fix (Android): Resolves an immediate cold-start crash introduced in v2.3.13.
• 1-Click Plan Import from Web Calculator: Morning schedules from familienwecker.de can now be imported directly via link or clipboard.
• Silent Background Alarm Re-Sync: Updates to wake times, buffer, or vacation mode automatically refresh alarms on family devices in the background.

## 2.3.13 – 2027-01-02
• 1-Click Plan Import from Web Calculator: Morning schedules calculated on familienwecker.de can now be imported directly into the app via link or clipboard, including profile selection for up to 6 people.
• Silent Background Alarm Re-Sync: Overnight updates to wake times, buffer, or vacation mode on one device automatically update system alarms on other family devices in the background—even with alert banners muted.
• Stronger Abuse Protection & Cleanup: Added IP-based rate limiting for family join/create flows, client-side Firebase App Check initialization, and internal code cleanup.

## 2.3.12 – 2026-12-29
• More Reliable Weekday Scheduling: Off-days without a dedicated weekday entry are now treated consistently as paused across iOS and Android so your next active wake-up day is always scheduled ahead.
• Safer Account Deletion Flow: Live family sync and push notifications stay active without interruption if an account deletion attempt fails or requires a recent sign-in.

## 2.3.11 – 2026-12-26
• Cleaner Design & Settings: Unified spacing, clearer profile, language, and vacation pickers, plus direct in-app account deletion.
• Faster Setup: New profiles start with active weekdays (Mon–Fri), member cards show active days & wake times, and time selection includes a clock dial.

## 2.3.10 – 2026-12-23
• Consistent Alarm & Snooze Logic: iOS and Android now handle profiles without per-weekday schedules and active snoozes identically across multi-day lookaheads.
• Privacy & Support: Added automated 12-month backend cleanup for feedback data and unified all support contact links to hey@goork.de.

## 2.3.9 – 2026-12-21
⚡ Memory & Security:
• Lower Memory Footprint: Onboarding artwork and the Panda animation now use significantly less RAM on Android and iOS, and cached animation frames are cleared automatically when moving to the background.
• Smaller App & Security Updates: Improved Android R8 code shrinking, unified support contact address, and updated security dependencies across Cloud Functions and release tooling.

## 2.3.8 – 2026-12-17
🔒 Security & Maintenance:
• iOS Firebase Security Update: Updated `firebase-ios-sdk` requirement to `12.19.3` (mitigating the compromised eMudhra intermediate CA certificates in Cloud Firestore while keeping `GoogleSignIn-iOS` compatibility).
• Play Integrity Hardening: `verifyIntegrityToken` now requires a valid nonce (16–128 chars) with server-side single-use replay protection (`_integrity_nonces`, 15-minute TTL).
• Code & Docs Cleanup: Moved remaining hardcoded Android UI colors into centralized `Color.kt` theme tokens and aligned `README.md`, `ARCHITECTURE.md`, and store listing documentation.

## 2.3.7 – 2026-12-16
• Reliable Snooze Handling: Active snoozes are preserved across phone restarts, and stopping an alarm during a snooze pause immediately schedules your next wake-up day.
• Smarter Multi-Day Planning: On your days off, FamWake schedules your next active wake-up day right away—even while other family members still have alarms today—and always keeps your chosen alarm sound.

## 2.3.6 – 2026-12-10
• Reliable Family Profiles: Saving members with full 7-day schedules is now much more reliable, profiles can be taken over on a new phone, and parents can manage child profiles from any device.
• Clearer Everyday Hints: Connection and permission messages are now explained in plain language.
• Faster Weekday Copy: "Copy to other days" now sits right below the day's times with one-tap presets for Mon–Fri, Sat–Sun, and all days.

## 2.3.5 – 2026-12-09
✨ New & Improved:
• More Reliable Wake-Up & Night-Shift Scheduling: Wake windows spanning midnight, multi-day off-day gaps (up to 7 days ahead), and daylight-saving transitions are now calculated identically on Android and iOS; on Android, system back gestures on the ringing screen no longer skip scheduling the next day's alarm.
• Instant Offline Actions & Resilient Sync: Edits to members, wake order, pause toggles, and vacation dates apply immediately locally without waiting for the network, sync seamlessly in the background, and preserve local caches across updates and device reboots.
• Improved Push Alerts & Evening Reminders: "Bathroom is free!" notifications include the sender's name with an audible alert on all platforms, schedule changes on child profiles reliably notify connected parents, and evening check-in reminders resume automatically after vacations.
• Accurate Localization Across All 26 Languages: Fixed language detection for verification and password-reset emails (including system default, Norwegian, Simplified Chinese, and German dialects), repaired invite and verification placeholders, and completed full screen-reader translations across all supported languages.
• Accessibility, Contrast & UX Parity: Higher WCAG AA contrast on profile avatars, snooze controls, and status banners, full Reduced Motion support, larger touch targets, VoiceOver schedule reordering on iOS, profile unclaiming ("No profile"), and confirmation dialogs before leaving a family or signing out.

## 2.3.4 – 2026-12-09
🔧 Stability & Reliability:
• Clearer Messages & Smoother Daily Resets: Missing permissions or wake-up status updates now show clear messages instead of "Unknown", and automatic daily resets run more reliably without unexpected error banners.
• More Reliable Schedules: Saved wake-up times are consistently stored in a clean hour-minute format so existing and new family profiles can always be updated without issues.

## 2.3.3 – 2026-12-08
🔧 Stability & Reliability:
• Reliable Schedule Notifications: Automated daily updates no longer block immediately following manual changes, ensuring family members are notified reliably.
• Clean Build Configuration: Fixed configuration handling for optional anonymous usage analytics in release builds.

## 2.3.2 – 2026-12-04
🔒 Security & Maintenance:
• iOS Lock-Screen Protection: `ToggleGlobalAlarmIntent` now requires authentication (`IntentAuthenticationPolicy.requiresAuthentication`) before toggling the global alarm.
• Backend Hardening: Server-timestamp validation on `pushMeta` writes, safer `_pushLocks` acquisition order in `onMemberScheduleChanged`, and fallback IP rate-limiting bucket for `sendBrandedResetEmail`.
• CI Workflow Hygiene: Pinned remaining GitHub Actions to full commit SHAs in `baseline-profile.yml` and isolated Python `venv` for hash-pinned metadata generation in release pipelines.

## 2.3.1 – 2026-11-19
✨ New & Improved:
• Unified Alarm & Snooze Logic: Centralized alarm planning on Android and snooze state handling on iOS ensure more consistent schedule resolution, grace periods, and snooze limits.
• More Reliable Error Handling & Sync: Unified error mapping and tighter cloud repository boundaries on Android and iOS improve stability during network and sync issues.
• Hardened Backend & Release Pipeline: Strengthened backend access and rate checks alongside hash-verified build dependencies in release workflows.

## 2.3.0 – 2026-11-16
✨ New & Improved:
• Accurate Timezones & Day Transitions: Families persist their timezone upon creation so automated daily resets and morning schedules align accurately worldwide.
• Reliable Vacation Scheduling: Wake-up times for the first day after a vacation are computed ahead of time, while snooze boundaries and evening reminders consistently use Gregorian calendar formatting.
• Stronger Offline & Cloud Sync: Families created offline now synchronize automatically on the next online app launch, state changes consistently update activity timestamps, and active families are reliably protected from inactivity cleanup.
• Seamless Family Management: Improved creator handover when leaving a family, refined deletion checks, and reliable alarm state persistence across quick toggles and device restarts.
• Accessibility & Localization: Fully localized accessibility descriptions in the morning timeline, complete language coverage for legal links, and hardened build and repository hygiene.
• Faster App Startup: Precompiled startup profiles accelerate cold starts of the main view and wake-up screen immediately after app updates.

## 2.2.12 – 2026-11-14
✨ New & Improved:
• Feedback & Ratings: Gentle in-app rating prompt after the first few days of use, paused during early morning hours.
• Clearer Store Listings: Localized app titles and refined descriptions across all supported languages.

## 2.2.11 – 2026-11-13
✨ New & Improved:
• More Reliable Alarms & Persistence: Saved schedules, alarm sounds, and buffer settings work together more reliably after a device restart.
• Stronger Cloud Security: Family profiles and backend requests undergo stricter checks and are better protected against unauthorized changes.
• Clean Default Configuration: Telemetry and email settings are strictly separated from the public source code so local builds and forks never send unintended data.
• Complete Translations: Missing labels for shift schedules, pause states, and alarm actions have been added across all supported languages.

## 2.2.10 – 2026-11-12
✨ New & Improved:
• Maximum Alarm Precision: Cross-platform alignment of wake time calculations, day transitions, and snooze absorption between Android and iOS using unified test vectors.
• Enhanced Cloud Security: Fine-grained cloud security rules protect family configurations against unauthorized updates and validate input data rigorously.
• Transparent Licensing: Open-source documentation updated with official App Store and SDK linking permissions under GPLv3 Section 7.

## 2.2.9 – 2026-11-03
✨ New & Improved:
• Maximum Alarm Accuracy: Unified wake-up calculation logic and seamless alarm rescheduling when system permissions change.
• Local Data Protection: Robust local storage safeguards your family profiles and schedules against data loss during app updates.
• Enhanced Synchronization: Prevents duplicate family creation during network shifts and ensures seamless account deletion.
• Dependable Snooze Behavior: Calendar-accurate snooze daily boundaries prevent premature resets and guarantee reliable repeat alarms after app restarts.
• Refined Stability & Localization: Modular settings, complete translations for quick actions, and locale-aware date and time formatting worldwide.

## 2.2.8 – 2026-10-30
✨ New & Improved:
• Maximum Alarm Reliability After Reboots: Scheduled wake-up calls now trigger reliably even after overnight device restarts before first unlock.
• Precise Wake Times: Recovery alarms following brief device restarts no longer overwrite your saved daily wake-up schedule.
• Robust Snooze Behavior: The repeated snooze counter is preserved accurately across app restarts without premature resets.
• Clean Logout Handling: Notification tokens are deregistered cleanly from the cloud upon logout to prevent orphan messages.
• Enhanced Stability: Hardened external information links and reliable local cache clearing when members are removed.

## 2.2.7 – 2026-10-26
✨ New & Improved:
• Precise Scheduling: Reliable buffer calculation in the family morning timeline, even when members without bathroom needs are scheduled.
• Secure Logout: Complete cleanup of local data and reliable cancellation of active alarms upon logout or account deletion.
• Maximum Alarm Reliability: Optimized snooze behavior, robust alarm handling across timezone changes, and seamless next-day scheduling for missed alarms.

## 2.2.5 – 2026-10-22
✨ Improved:
• Reliable Next-Day Alarms: Marking "Already awake" or stopping your alarm immediately schedules tomorrow's alarm while keeping today's bathroom plan unchanged.
• Custom Breakfast Duration: Personal breakfast durations stay saved across all schedule updates.
• Accurate Morning Plan: Improved conflict detection for fixed wake-up times and dependable daily resets.
• Language Quality: Completed translations and formatting in all languages.

## 2.2.4 – 2026-10-10
✨ Improved:
• Reliable Scheduling: Clearer feedback on schedule conflicts in the morning plan for effortless coordination.
• Seamless Invitations: Detected invitation codes from the clipboard are now cleanly localized in all languages.
• Peak Stability: Enhanced alarm dismissal and optimized background routines ensure a consistently smooth wake-up experience.

## 2.2.3 – 2026-10-09
✨ Improved:
• Early Bird Flexibility: Morning routines now adapt smoothly and reliably to early schedules before 4:00 AM.
• Smooth Navigation: Popups and settings can now be dismissed even more intuitively.
• Enhanced Reliability: Precise time synchronization and rock-solid background routines for the whole family.
• Resource Efficient: Reduced energy and memory usage for helpful tips and notifications.

## 2.2.2 – 2026-10-09
✨ Improved:
• Punctual Evening Reminder: Your daily evening reminder now arrives right on time to help you prepare for tomorrow.
• Reliable Synchronization: Large family profiles and routine adjustments sync even more smoothly in the background.
• Seamless Experience: Optimized data cleanup and background enhancements ensure reliable everyday performance.

## 2.2.1 – 2026-10-08
✨ Improved:
• Seamless Family Joining: Invite codes copied to your clipboard are now automatically detected and pre-filled when opening the join screen.
• Quick Paste: New dedicated paste button directly in the code input field for effortless code entry.
• Instant Feedback: A clear confirmation badge immediately indicates when your invite code has been recognized.

## 2.2.0 – 2026-10-08
✨ Improved:
• Flexible Alarms: Setting a later alarm for the same day now activates reliably right away, and the "Already awake?" button is immediately available as expected.

## 2.1.24 – 2026-10-07
✨ Improved:
• Better Readability: Introduction texts now adjust smoothly to all screen sizes without buttons or page indicators overlapping.
• Localized Dates: Schedule dates and weekdays now follow your regional formatting conventions naturally.
• Clearer Feedback: When creating your first family profile, you now receive an immediate confirmation that your alarms are active.
• Safer Notices: Connection notices can now be easily dismissed at any time without accidentally leaving your family.
• Cleaner Schedules: Profiles without bathroom time no longer display redundant time slots.
• Streamlined Header: The top navigation area is now cleaner and more compact on every device.
• Easier Controls: Adjusting the bathroom buffer time is now smoother and free from overlapping buttons.

## 2.1.23 – 2026-10-05
✨ Improved:
• Reliable synchronization: Family updates and status indicators now sync even more dependably and without lag.
• Clearer connection notices: You now receive helpful and clear feedback whenever your internet connection is unavailable.
• Smooth family switching: Joining or creating a new family group is now completely seamless.

## 2.1.22 – 2026-10-01
✨ Improved:
• Seamless updates: Your family and settings stay immediately active after updating without showing the intro tour again.
• Dependable wake-up schedules: Existing alarms automatically resume right away as scheduled.

## 2.1.21 – 2026-10-01
✨ Improved:
• Reliable alarms: All family alarms stay safely set, even after restarting your device.
• Guaranteed to wake you: Your alarm sound now rings dependably at full volume in every situation.
• Easier routine planning: Adjusting the order of your morning schedule is now smoother and fully accessible.
• Noticeably faster: Changing and saving settings is instant and lag-free.

## 2.1.20 – 2026-09-25
✨ Improved:
• Reliable Morning Routines: Enhanced stability and seamless wake-up and snooze coordination for the whole family.
• Seamless Synchronization: Updates to schedules and awake statuses sync even more dependably.
• Clearer Guidance: Easy-to-understand feedback for connection issues and schedule adjustments.

## 2.1.19 – 2026-09-20
✨ What's New & Improved:
• Instant Synchronization: Changes to wake-up times, weekly schedules, or bathroom order now sync immediately across the entire family.
• Real-Time Awake Status: Turning off your alarm in the morning now instantly lets everyone in the family know you are awake.
• Smarter Daily Reset: The automatic daily schedule reset now adapts even more precisely to each family member's individual plan.
• Enhanced Reliability: Multiple under-the-hood improvements ensure a smoother, even more dependable wake-up routine and cleaner notifications.

## 2.1.18 – 2026-09-19
✨ Improved:
• Reliable Schedule Calculation: Automatic schedule planning for late shifts and early morning routines is now even more precise.
• Punctual Daily Reset: Daily alarm and snooze quotas reliably reset on time every morning for the entire family.

## 2.1.17 – 2026-09-14
✨ Improved:
• Faster Start: The intro is now streamlined to 3 quick steps. Tap "Skip" to get started right away.
• Smooth Setup: No unexpected popups when opening the app – turn on notifications for alarms and reminders with a single tap.
• Direct Sign-In: Returning users can now log into their existing account right from the welcome screen.
• Polish: Clearer confirmation messages and settings across all menus.

## 2.1.16 – 2026-09-10
✨ Improved:
• Stable Vacation End: Ending vacation mode early now works smoothly without app crashes.
• Clean Dashboard: Active vacation mode is now displayed in a single, compact overview card without clutter.
• Intuitive Holiday Presets: Choose holiday duration in an easy-to-read grid (7 days, 14 days, end of month, or custom date).

## 2.1.15 – 2026-09-10
✨ Improved:
• Vacation Mode with Sleep-In Protection: Alarms pause during holidays and turn back on automatically right on your first school or work day.
• Clear Preview & Presets: A 2-line display shows your last free day and first alarm. Pick holiday presets with a single tap (+1 or +2 weeks).
• Smoother Morning Routine: "Bathroom is free!" appears right after waking up and stays easily accessible even after your alarm.

## 2.1.14 – 2026-09-10
✨ Improved:
• Reliable Schedule Saving: Newly created profiles and alarm times now remain safely saved even after closing and reopening the app.
• Ready Instantly: Your family members and alarms are ready without delay on every app launch.

## 2.1.13 – 2026-09-10
✨ Improved:
• Solid Protection: Your family, alarms, and profile settings are always safely preserved, even offline or with a weak connection.
• Breakfast Times Saved: Schedule adjustments now reliably keep your customized breakfast durations intact.
• Clearer Translations: Text corrections across all languages provide an even smoother experience.

## 2.1.12 – 2026-09-09
✨ Improved:
• Reliable Sign-In: Your profile and family are safely preserved at all times, even after signing out and back in.
• Ready Instantly: Your alarms and family members are immediately visible whenever you open the app.
• Seamless Synchronization: Alarm schedules and vacation times stay reliably up to date across all your devices.

## 2.1.11 – 2026-09-06
✨ New:
• "Bathroom is free!" signal: Let the next person know with a single tap as soon as the bathroom is ready.
• Custom breakfast time: Easily adjust breakfast duration for each family member to fit your morning routine.
• Vacation mode: Pause alarms during holidays – evening reminders stay silent until right before school starts again.

## 2.1.10 – 2026-09-03
✨ Improved:
• Clearer Error Messages: Technical error messages during network disruptions have been replaced with helpful, easy-to-understand guidance.
• Accessibility & Usability: Full screen reader support across all controls in every supported language, plus a dedicated close button on all sheets and menus.
• Optimized Telemetry & Stability: Streamlined background operations keep everything running smoothly while preserving battery life.

## 2.1.9 – 2026-09-01
✨ New & Improved:
• Evening Check-In Reminder: A gentle reminder at 8:30 PM prompts you in the evening to quickly double-check tomorrow morning's alarm schedule so everyone is ready.
• Complete Control: Easily enable or disable the evening reminder anytime with a single tap in your profile settings.
• Privacy & Stability: Optimized background and telemetry handling ensures higher reliability while conserving battery life.

## 2.1.8 – 2026-09-01
✨ Improved:
• Enhanced Privacy & Stability: A leaner, privacy-first background measurement ensures maximum reliability and a stable routine – completely anonymous with no personal data.
• Smoother Performance: Under-the-hood synchronization optimizations keep everything running seamlessly while conserving battery life.

## 2.1.7 – 2026-08-31
✨ Improved:
• Enhanced Privacy & Stability: A leaner, privacy-first background measurement ensures maximum reliability and a stable routine – completely anonymous with no personal data.
• Smoother Performance: Under-the-hood synchronization optimizations keep everything running seamlessly while conserving battery life.

## 2.1.6 – 2026-08-31
✨ New & Improved:
• Gentle Wake-Up: Alarms now start softly and gently increase in volume over 30 seconds – ensuring a calm, stress-free morning for the whole family.
• Flexible Settings: Easily toggle the gentle volume rise on or off anytime directly in your profile settings.

## 2.1.5 – 2026-08-26
✨ Improved:
• Reliable through time changes: Automatic daylight saving time protection ensures your alarm rings reliably at your scheduled time.
• Quick toggle access: Conveniently turn your alarm on and off directly from your phone's quick settings.
• Polished app tour & settings: Clean text formatting and improved layout across the onboarding tour and settings.

## 2.1.4 – 2026-08-24
✨ Improved:
• Compact header: A sleeker top bar provides a clearer overview and puts the focus directly on your family schedule.
• Instant language switching: Changing your language now updates the entire app immediately and reliably.
• Cleaner settings: Streamlined settings layout and footer design for an easier overview.

## 2.1.3 – 2026-08-24
✨ Improved:
• Flexible early wake-up: The "Already awake" button now appears precisely 4 hours before your upcoming alarm, allowing you to dismiss it early without stress.
• Enhanced reliability: Under-the-hood optimizations ensure even more dependable alarms.

## 2.1.2 – 2026-08-23
✨ Improved:
• Right on schedule: Editing a family member now immediately opens the currently selected day of the week.
• Tactile feedback: Gentle vibration when toggling alarms, tapping "Already awake", and adjusting buffer times.
• Calmer top bar: Header icons stay firmly in place without jumping during status updates.
• Smoother experience: Faster, more responsive settings menu.

## 2.1.1 – 2026-08-08
✨ Improved:
• Better translations: Fixed localization bugs where raw placeholders (like "minutes_suffix" or "sound_name_standard") were shown in the bathroom duration picker or alarm sound settings. The profile badge ("You") is now correctly translated in all languages.
• Stable profile colors: The background colors for profile initials in the member list now remain stable and constant, rather than changing randomly upon app restart.
• Reliable sharing: The invitation text for your family code is now generated and copied reliably in all scenarios.

## 2.1.0 – 2026-08-06
✨ Improved:
• Reliable wake-up: Fixed issues where alarms rang at the wrong time or multiple times.
• Easy sharing: Joining a family via shared links now works smoothly, and the invitation text is generated correctly.

## 2.0.7 – 2026-07-24
✨ Improved:
• Reliable wake-up: Fixed an issue where the snooze function incorrectly overrode the “already awake” option.

## 2.0.6 – 2026-07-22
✨ Improved:
• Future-proof: We updated the app under the hood to comply with the latest app store guidelines and ensure maximum stability.
• Clean code: Removed an unused Lottie placeholder for a cleaner codebase.

## 2.0.5 – 2026-07-20
✨ Improved:
• Faster startup & smaller size: We optimized the design and load times so the app runs even smoother and takes up less storage on your device.
• Better wake-up experience: The ringing alarm screen now flows even more seamlessly onto modern displays.
• Reliable links: Links in the settings menu now open without errors.

## 2.0.4 – 2026-07-16
✨ Improved:
• The settings button no longer jumps around while the app syncs in the background.
• General stability and performance improvements under the hood.

## 2.0.3 – 2026-07-14
✨ Improved:
• Optimized readability: Text in the quick app tour is no longer cut off on smaller screens.
• Enhanced security when submitting feedback messages.

## 2.0.2 – 2026-07-12
✨ Improved:
• More stable navigation – no more crash when quickly switching between settings and main screen
• Consistent close buttons across all dialogs and overlays
• Back button text no longer truncated
• Faster and more robust backend operation through internal optimization

## 2.0.1 – 2026-06-24
🆕 Offline Mode – Create families and manage members without internet. Auto-sync when you're back online.

✨ Improved:
• Full alarm setup works without network
• Data survives app restart even offline (iOS + Android)
• Faster app launch with local cache
• Leaving a family now works even if the family no longer exists

## 2.0.0 – 2026-06-18
🆕 Family Snooze Sync – When someone snoozes, everyone's schedule adjusts automatically. Snooze counter and 💤 indicator show live status.

✨ Improved:
• Lock screen snooze works reliably again
• Snooze counter correctly shows 1/2, 2/2 (instead of always 1/2)
• Initials avatars in the member list
• Accessibility: labels for all interactive elements
• Night shift times correctly recognized
• No more ghost alarms – even when pausing a member
• Snooze state survives device reboot

## 1.9.17 – 2026-06-03
• Snooze rings reliably again, phone stays locked
• Smoother scrolling in alarm schedule
• No accidental screen unlock after stop/snooze
• Improved accessibility for screen readers

## 1.9.16 – 2026-06-03
• Snooze completely reworked – rings reliably after 5 min
• Alarm stop opens the app directly
• No more double/overlapping alarm sounds
• Stable offline mode with safe rollback

## 1.9.15 – 2026-06-01
• New members have alarms off by default (opt-in per day)

## 1.9.14 – 2026-05-29
• Disabled buttons more readable in light/dark mode
• Clear messages when purchases are unavailable

## 1.9.13 – 2026-05-28
• Help texts and tips restored
• Unified design (buttons, inputs, contrasts)
• Brand-compliant Google login button
• Alarm screen adapts to notch
• Registration bug fixed

## 1.9.12 – 2026-05-26
• Bathroom buffer correctly calculated for next member
• Manual 0-min overrides reliably override global buffer
• Italic display for inherited buffer values

## 1.9.11 – 2026-05-26
• Account deletion removes all data completely
• Inactive test accounts cleaned up after 30 days
• Cleaner UI with fewer tooltips

## 1.9.10 – 2026-05-25
• Confirmation for reorder changes (today only / whole week)
• "Already awake" button stays visible on alarm day
• Push only for manual changes, no auto-reset notifications

## 1.9.9 – 2026-05-23
• AutoFix only adjusts the selected weekday
• Rare app start crash fixed
• Schedule details hidden during unsolvable conflicts

## 1.9.8 – 2026-05-22
• Weekday plans: order and times individually adjustable per day
• New empty state for days without alarms

## 1.9.7 – 2026-05-22
• Stability improvements at app start
• Review prompts at better times
• Better theme behavior and more readable error tiles

## 1.9.6 – 2026-05-21
• Buffer tooltip explains the feature
• No more crash when starting via alarm notification
• Modernized settings storage
• Color adjustments to sleep theme

## 1.9.5 – 2026-05-20
• Simple mode for members without fixed bathroom order
• Full feature set on all platforms
• Automatic profile restore after reinstall

## 1.9.4 – 2026-05-16
• Buffer after bathroom (global or individual)
• Invite family via share button
• Automatic 12h/24h format
• Compact member cards with icons

## 1.9.3 – 2026-05-15
• Material icons instead of emojis throughout
• Icons in settings and member editor

## 1.9.2 – 2026-05-13
• More complete translations in all languages
• Performance optimizations

## 1.9.1 – 2026-05-10
• Shorter onboarding
• New "Add" button at bottom right
• Better contrast on family cards
• "Awake" button appears 2h before alarm

## 1.9.0 – 2026-05-06
🆕 Start without account – create or join a family without registration.
7 new languages (22 total).

• Profile recognized instantly after reinstall
• Smarter AutoFix for time conflicts
• Revamped onboarding with mascot
• Verification emails open the app directly
• Various bugfixes (double alarms, language, sync)

## 1.8.0 – 2026-04-21
🆕 Push notifications for schedule changes. Push toggle in settings. Family events. Smart review system. 20 wake-up quotes.

• Live sync across all devices
• More reliable alarm on lock screen
• Keyboard dialog instead of clock for time selection
• Stability and design improvements

## 1.7.0 – 2026-04-06
🆕 Permission warning. Auto profile linking. Weekday planning.
• Various bugfixes (alarm after toggle, "awake" button, sync)

## 1.6.0 – 2026-03-23
• Improved invite link feedback
• Correct time calculation around midnight

## 1.5.0 – 2026-03-21
🆕 Onboarding tour with panda. New app icon. Feedback feature.

## 1.4.0 – 2026-03-19
🆕 Onboarding tour (5 screens). Better password manager compatibility.

## 1.3.0 – 2026-03-17
🆕 In-app rating. Better display of inactive days.

## 1.2.0 – 2026-03-17
🆕 Feedback screen. Weekday configuration. Bugfixes.

## 1.1.0 – 2026-03-15
🆕 Snooze (5 min) with banner and cancel. Reliable alarm after restart.

## 1.0.0 – 2026-03-12
🎉 First release – Family alarm clock with bathroom planning and invite codes.
