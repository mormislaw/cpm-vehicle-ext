package app.morphe.patches.mapsautomotive

import app.morphe.patcher.patch.bytecodePatch

// Hide the report launcher icon.
//
// The core patch (AutomotiveMicroGPatch.addReportActivity) adds the problem-report screen as its own
// launcher entry ("Report" and the app name), turned on at the first app start by
// ReportPatch.setLauncherEntry. On a head unit that shows one icon per app that is enough, but here the
// user wants a single Maps icon on the home screen, not a second "Report Maps" icon beside it.
//
// This patch adds the "hide_report_launcher" marker to the APK's included-features list. The extension
// reads it (SafeMode.included): setLauncherEntry then keeps the launcher alias off, and reportPlace points
// the start toasts at Settings instead of the icon. The report screen itself is untouched and stays fully
// reachable from the inconspicuous "Report a problem" row in Maps' Settings (ReportPatch.getSettingsAction
// -> ReportActivity.open) and from the crash notification (ReportNotice -> ReportActivity), both of which
// start ReportActivity directly and never depend on the alias being enabled.
//
// Turn this patch off to get the upstream behaviour back (the "Report Maps" launcher icon).
@Suppress("unused")
val hideReportLauncherPatch = bytecodePatch(
    name = "Hide the report launcher icon",
    description = "Hides the \"Report\" launcher icon that the problem report adds, so only one Maps icon is on the " +
        "home screen. The report screen stays reachable from the \"Report a problem\" row in Maps' Settings and from " +
        "the crash notification. Turn this off to show the report icon in the launcher again.",
    default = true,
) {
    compatibleWith(compatibility)
    dependsOn(automotiveMicroGPatch)

    execute {
        IncludedFeatures.features += "hide_report_launcher"
    }
}
