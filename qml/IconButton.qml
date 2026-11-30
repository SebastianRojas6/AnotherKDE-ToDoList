import QtQuick
import org.kde.plasma.components as PC

PC.ToolButton {
    implicitWidth: 28
    implicitHeight: 28
    icon.width: 16
    icon.height: 16
    display: PC.AbstractButton.IconOnly
    Accessible.name: text
    PC.ToolTip.text: text
    PC.ToolTip.visible: hovered || visualFocus
    PC.ToolTip.delay: 550
}
