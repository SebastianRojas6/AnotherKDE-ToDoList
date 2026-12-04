import QtQuick

// Visual tokens taken from the Panel Colorizer islands in the taskbar.
QtObject {
    required property color ink
    required property color highlight
    required property color highlightedText
    required property color positive
    required property color negative
    required property real surfaceOpacity
    required property string fallbackMono

    readonly property color muted: Qt.alpha(ink, 0.6)
    // Panel Colorizer tints panel icons with the highlight hue at S 0.8, L 0.85.
    readonly property color tint: highlight.hslHue < 0 ? ink : Qt.hsla(highlight.hslHue, 0.8, 0.85, 1)
    readonly property color accent: highlight
    readonly property color accentText: highlightedText
    // The panel blurs behind a 50 % black island; a desktop widget cannot, so it stays more opaque.
    readonly property color islandColor: Qt.rgba(0, 0, 0, surfaceOpacity)
    readonly property color islandBorder: Qt.rgba(0, 0, 0, 0.5)
    readonly property color hover: Qt.alpha(ink, 0.08)
    readonly property color pressed: Qt.alpha(ink, 0.14)
    readonly property color track: Qt.alpha(ink, 0.15)
    readonly property int radius: 8
    readonly property int gap: 6
    readonly property string monoFamily: Qt.fontFamilies().indexOf("Adwaita Mono") >= 0 ? "Adwaita Mono" : fallbackMono
}
