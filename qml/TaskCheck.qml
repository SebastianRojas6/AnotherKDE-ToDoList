import QtQuick
import QtQuick.Templates as T
import org.kde.kirigami as Kirigami

T.AbstractButton {
    id: check
    required property PanelStyle look
    property bool done: false
    property bool interactive: true
    implicitWidth: 28
    implicitHeight: 28
    enabled: interactive
    hoverEnabled: interactive
    focusPolicy: interactive ? Qt.StrongFocus : Qt.NoFocus
    Accessible.role: Accessible.CheckBox
    Accessible.checkable: true
    Accessible.checked: done

    background: Item {
        Rectangle {
            anchors.centerIn: circle
            width: circle.width + 6
            height: width
            radius: width / 2
            color: "transparent"
            border.width: 1
            border.color: check.look.tint
            visible: check.visualFocus
        }
        Rectangle {
            id: circle
            anchors.centerIn: parent
            width: 16
            height: 16
            radius: 8
            color: check.done ? check.look.positive : check.hovered ? check.look.hover : "transparent"
            border.width: check.done ? 0 : 1.5
            border.color: check.hovered ? check.look.tint : Qt.alpha(check.look.tint, 0.6)
            scale: check.pressed ? 0.86 : 1
            Behavior on color {
                ColorAnimation { duration: Kirigami.Units.longDuration }
            }
            Behavior on scale {
                NumberAnimation { duration: Kirigami.Units.shortDuration }
            }
            Kirigami.Icon {
                anchors.centerIn: parent
                width: 12
                height: 12
                source: "object-select-symbolic"
                isMask: true
                color: Qt.rgba(0, 0, 0, 0.85)
                opacity: check.done ? 1 : 0
                scale: check.done ? 1 : 0.4
                Behavior on opacity {
                    NumberAnimation { duration: Kirigami.Units.longDuration }
                }
                Behavior on scale {
                    NumberAnimation { duration: Kirigami.Units.longDuration; easing.type: Easing.OutBack }
                }
            }
        }
    }
    contentItem: Item {}
}
