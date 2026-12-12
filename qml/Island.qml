pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Effects
import org.kde.kirigami as Kirigami

// A Panel Colorizer island: 50 % black over the blurred wallpaper, a 2 px border over the fill and a 5 px shadow.
Item {
    id: island
    required property PanelStyle look
    property bool focused: false
    property real padding: 6
    default property alias content: body.data

    // Adds up the positions of every ancestor, so it changes whenever the island moves on the desktop.
    readonly property point placement: {
        let x = 0;
        let y = 0;
        for (let item = island; item; item = item.parent) {
            x += item.x;
            y += item.y;
        }
        return Qt.point(x, y);
    }

    // The same shadow as Panel Colorizer. With a transparent fill it only shows outside the island.
    Kirigami.ShadowedRectangle {
        anchors.fill: parent
        radius: island.look.radius
        color: "transparent"
        shadow.size: island.look.shadowSize
        shadow.color: "black"
    }
    // KWin blurs what is behind the panel but nothing behind a desktop widget, so the island blurs the wallpaper.
    Loader {
        active: island.look.wallpaper !== null
        sourceComponent: Item {
            id: backdrop
            readonly property Item wallpaper: island.look.wallpaper
            readonly property int reach: island.look.blurRadius
            // How far the capture extends past each side of the island.
            property real marginLeft: 0
            property real marginTop: 0
            property real marginRight: 0
            property real marginBottom: 0
            property bool placed: false

            function follow(): void {
                const topLeft = island.mapToItem(wallpaper, 0, 0);
                const bottomRight = island.mapToItem(wallpaper, island.width, island.height);
                // Like KWin, blur only what is on screen: past the wallpaper's edges the blur repeats the edge pixels.
                marginLeft = Math.min(reach, Math.max(0, topLeft.x));
                marginTop = Math.min(reach, Math.max(0, topLeft.y));
                marginRight = Math.min(reach, Math.max(0, wallpaper.width - bottomRight.x));
                marginBottom = Math.min(reach, Math.max(0, wallpaper.height - bottomRight.y));
                capture.sourceRect = Qt.rect(topLeft.x - marginLeft, topLeft.y - marginTop,
                                             bottomRight.x - topLeft.x + marginLeft + marginRight,
                                             bottomRight.y - topLeft.y + marginTop + marginBottom);
                placed = true;
            }

            x: -marginLeft
            y: -marginTop
            width: island.width + marginLeft + marginRight
            height: island.height + marginTop + marginBottom
            Component.onCompleted: follow()

            Connections {
                target: island
                function onPlacementChanged(): void { backdrop.follow(); }
                function onWidthChanged(): void { backdrop.follow(); }
                function onHeightChanged(): void { backdrop.follow(); }
            }
            Connections {
                target: backdrop.wallpaper
                function onWidthChanged(): void { backdrop.follow(); }
                function onHeightChanged(): void { backdrop.follow(); }
            }
            ShaderEffectSource {
                id: capture
                anchors.fill: parent
                sourceItem: backdrop.wallpaper
                visible: false
            }
            Item {
                id: shape
                anchors.fill: parent
                layer.enabled: true
                visible: false
                Rectangle {
                    x: backdrop.marginLeft
                    y: backdrop.marginTop
                    width: island.width
                    height: island.height
                    radius: island.look.radius
                }
            }
            MultiEffect {
                anchors.fill: parent
                visible: backdrop.placed
                source: capture
                autoPaddingEnabled: false
                blurEnabled: true
                blur: 1
                blurMax: backdrop.reach
                maskEnabled: true
                maskSource: shape
                maskThresholdMin: 0.5
                maskSpreadAtMin: 1
            }
        }
    }
    Rectangle {
        anchors.fill: parent
        radius: island.look.radius
        color: island.look.islandColor
    }
    Rectangle {
        anchors.fill: parent
        radius: island.look.radius
        color: "transparent"
        border.width: 2
        border.color: island.focused ? Qt.alpha(island.look.tint, 0.6) : island.look.islandBorder
        Behavior on border.color {
            ColorAnimation { duration: Kirigami.Units.shortDuration }
        }
    }
    Item {
        id: body
        anchors.fill: parent
        anchors.margins: island.padding
    }
}
