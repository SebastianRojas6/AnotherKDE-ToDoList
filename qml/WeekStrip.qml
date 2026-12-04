pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import QtQuick.Templates as T
import org.kde.kirigami as Kirigami
import org.kde.plasma.components as PC
import "dates.js" as Dates

RowLayout {
    id: strip
    required property PanelStyle look
    required property string selectedDay
    required property string today
    // Maps an ISO day to {total, done}.
    required property var summaries
    readonly property var days: weekOf(selectedDay)
    signal daySelected(string day)
    signal monthRequested()
    spacing: 1
    activeFocusOnTab: true
    Accessible.role: Accessible.Grouping
    Accessible.name: "Semana. Día elegido: " + Qt.locale().toString(Dates.atNoon(selectedDay), Locale.LongFormat)

    function shift(isoDay: string, offset: int): string {
        const date = Dates.atNoon(isoDay);
        date.setDate(date.getDate() + offset);
        return Dates.iso(date);
    }
    function weekOf(isoDay: string): var {
        const back = (Dates.atNoon(isoDay).getDay() - Qt.locale().firstDayOfWeek + 7) % 7;
        const week = [];
        for (let i = 0; i < 7; ++i) {
            week.push(shift(isoDay, i - back));
        }
        return week;
    }
    function select(isoDay: string): void {
        daySelected(isoDay > today ? today : isoDay);
    }
    function status(summary: var): string {
        if (!summary || summary.total === 0) {
            return "sin tareas";
        }
        return summary.done === summary.total ? "todo completado" : summary.done + " de " + summary.total + " completadas";
    }

    Keys.onLeftPressed: select(shift(selectedDay, -1))
    Keys.onRightPressed: select(shift(selectedDay, 1))
    Keys.onPressed: event => {
        if (event.key === Qt.Key_PageUp || event.key === Qt.Key_PageDown) {
            select(shift(selectedDay, event.key === Qt.Key_PageUp ? -7 : 7));
            event.accepted = true;
        }
    }

    IconButton {
        look: strip.look
        implicitWidth: 24
        text: "Semana anterior"
        icon.name: "go-previous-symbolic"
        onClicked: strip.select(strip.shift(strip.selectedDay, -7))
    }
    Repeater {
        model: 7
        T.AbstractButton {
            id: cell
            required property int index
            readonly property string isoDay: strip.days[index]
            readonly property var summary: strip.summaries[isoDay]
            readonly property bool selected: isoDay === strip.selectedDay
            Layout.fillWidth: true
            Layout.fillHeight: true
            Layout.minimumWidth: 18
            implicitHeight: column.implicitHeight + topPadding + bottomPadding
            padding: 3
            enabled: isoDay <= strip.today
            hoverEnabled: true
            focusPolicy: Qt.NoFocus
            Accessible.name: Qt.locale().toString(Dates.atNoon(isoDay), Locale.LongFormat) + ", " + strip.status(summary)
            onClicked: {
                strip.forceActiveFocus();
                strip.select(isoDay);
            }
            background: Rectangle {
                radius: 6
                color: cell.selected ? strip.look.accent : cell.hovered ? strip.look.hover : "transparent"
                border.width: cell.selected && strip.activeFocus ? 1 : 0
                border.color: strip.look.tint
                Behavior on color {
                    ColorAnimation { duration: Kirigami.Units.shortDuration }
                }
            }
            contentItem: ColumnLayout {
                id: column
                spacing: 1
                opacity: cell.enabled ? 1 : 0.35
                PC.Label {
                    Layout.alignment: Qt.AlignHCenter
                    text: Qt.locale().dayName(Dates.atNoon(cell.isoDay).getDay(), Locale.NarrowFormat).toUpperCase()
                    font.family: strip.look.monoFamily
                    font.pointSize: Kirigami.Theme.smallFont.pointSize - 1
                    color: cell.selected ? strip.look.accentText : strip.look.muted
                }
                PC.Label {
                    Layout.alignment: Qt.AlignHCenter
                    text: String(Dates.atNoon(cell.isoDay).getDate())
                    font.family: strip.look.monoFamily
                    font.weight: cell.isoDay === strip.today ? Font.Bold : Font.Normal
                    color: cell.selected ? strip.look.accentText : cell.isoDay === strip.today ? strip.look.tint : strip.look.ink
                }
                DayDot {
                    Layout.alignment: Qt.AlignHCenter
                    look: strip.look
                    summary: cell.summary
                }
            }
        }
    }
    IconButton {
        look: strip.look
        implicitWidth: 24
        text: "Semana siguiente"
        icon.name: "go-next-symbolic"
        enabled: strip.days[6] < strip.today
        onClicked: strip.select(strip.shift(strip.selectedDay, 7))
    }
    IconButton {
        look: strip.look
        implicitWidth: 24
        text: "Elegir mes"
        icon.name: "view-calendar-month-symbolic"
        onClicked: strip.monthRequested()
    }
}
