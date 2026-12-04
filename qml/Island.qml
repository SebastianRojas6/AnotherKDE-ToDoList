pragma ComponentBehavior: Bound

import QtQuick
import org.kde.kirigami as Kirigami

Item {
    id: island
    required property PanelStyle look
    property bool focused: false
    property real padding: 6
    default property alias content: body.data

    // Keep the shadow outside the island so the wallpaper shows through.
    Repeater {
        model: 5
        Rectangle {
            required property int index
            anchors.fill: island
            anchors.margins: -index - 1
            radius: island.look.radius + index + 1
            color: "transparent"
            border.width: 1
            border.color: Qt.rgba(0, 0, 0, (5 - index) * 0.05)
        }
    }
    Rectangle {
        anchors.fill: parent
        radius: island.look.radius
        color: island.look.islandColor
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
