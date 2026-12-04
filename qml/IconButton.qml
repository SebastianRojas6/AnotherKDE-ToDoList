import QtQuick
import org.kde.plasma.components as PC

PC.ToolButton {
    id: button
    required property PanelStyle look
    implicitWidth: 28
    implicitHeight: 28
    icon.width: 16
    icon.height: 16
    icon.color: look.tint
    display: PC.AbstractButton.IconOnly
    Accessible.name: text
    PC.ToolTip.text: text
    PC.ToolTip.visible: hovered || visualFocus
    PC.ToolTip.delay: 550
    background: Rectangle {
        radius: 6
        color: button.down ? button.look.pressed : button.hovered ? button.look.hover : "transparent"
        border.width: button.visualFocus ? 1 : 0
        border.color: button.look.tint
    }
}
