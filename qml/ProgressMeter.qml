import QtQuick
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import org.kde.plasma.components as PC

RowLayout {
    id: meter
    required property PanelStyle look
    required property int done
    required property int total
    readonly property bool complete: total > 0 && done === total
    visible: total > 0
    spacing: 6
    Accessible.role: Accessible.ProgressBar
    Accessible.name: done + " de " + total + " completadas"

    PC.Label {
        text: meter.done + "/" + meter.total
        font.family: meter.look.monoFamily
        font.pointSize: Kirigami.Theme.smallFont.pointSize
        color: meter.complete ? meter.look.positive : meter.look.tint
        Behavior on color {
            ColorAnimation { duration: Kirigami.Units.longDuration }
        }
    }
    Rectangle {
        implicitWidth: 44
        implicitHeight: 4
        radius: 2
        color: meter.look.track
        Rectangle {
            height: parent.height
            radius: 2
            width: meter.total > 0 ? parent.width * meter.done / meter.total : 0
            color: meter.look.positive
            Behavior on width {
                NumberAnimation { duration: Kirigami.Units.longDuration; easing.type: Easing.OutCubic }
            }
        }
    }
}
