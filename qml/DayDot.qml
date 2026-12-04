import QtQuick

// Green when every task of the day was finished, hollow when some stayed open.
Rectangle {
    required property PanelStyle look
    property var summary
    readonly property bool hasTasks: !!summary && summary.total > 0
    readonly property bool complete: hasTasks && summary.done === summary.total
    implicitWidth: 5
    implicitHeight: 5
    radius: width / 2
    opacity: hasTasks ? 1 : 0
    color: complete ? look.positive : "transparent"
    border.width: complete ? 0 : 1
    border.color: look.tint
}
