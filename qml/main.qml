pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import org.kde.plasma.clock as PlasmaClock
import org.kde.plasma.components as PC
import org.kde.plasma.core as PlasmaCore
import org.kde.plasma.plasmoid
import "dates.js" as Dates

PlasmoidItem {
    id: root
    width: 290
    height: 220
    preferredRepresentation: fullRepresentation
    Plasmoid.backgroundHints: PlasmaCore.Types.NoBackground
    Plasmoid.status: typing ? PlasmaCore.Types.AcceptingInputStatus : PlasmaCore.Types.ActiveStatus

    property bool typing: false
    property bool historyOpen: false
    property string historyDay: ""
    readonly property string today: Dates.iso(clock.dateTime)
    readonly property string displayedDay: historyOpen ? historyDay : today
    property int completed: 0
    property string message: ""
    property bool ready: false

    readonly property color ink: appPalette.text
    readonly property color accent: appPalette.highlight
    readonly property color outline: Qt.alpha(ink, 0.17)

    function refresh(): void {
        if (!ready || !displayedDay.length) {
            return;
        }
        const rows = taskStore.tasksForDay(displayedDay);
        // Keep keyboard focus and open menus when only a title or check changes.
        const sameTasks = rows.length === taskModel.count
            && rows.every((task, index) => task.taskId === taskModel.get(index).taskId);
        if (sameTasks) {
            rows.forEach((task, index) => taskModel.set(index, task));
        } else {
            taskModel.clear();
            for (const task of rows) {
                taskModel.append(task);
            }
        }
        completed = rows.filter(task => task.done).length;
    }
    function switchView(): void {
        message = "";
        if (!historyOpen) {
            historyDay = today;
        }
        historyOpen = !historyOpen;
    }

    PlasmaClock.Clock { id: clock; trackSeconds: false }
    SystemPalette { id: appPalette }
    ListModel { id: taskModel }
    TaskStore {
        id: taskStore
        onChanged: Qt.callLater(root.refresh)
        onErrorOccurred: message => root.message = message
    }
    onDisplayedDayChanged: Qt.callLater(refresh)
    onTodayChanged: {
        if (historyOpen && historyDay > today) {
            historyDay = today;
        }
    }
    Component.onCompleted: {
        ready = true;
        refresh();
    }

    fullRepresentation: Item {
        Layout.minimumWidth: 232
        Layout.minimumHeight: 174
        Layout.preferredWidth: 290
        Layout.preferredHeight: 220

        // Keep the shadow outside the card so the wallpaper shows through.
        Repeater {
            model: 5
            Rectangle {
                required property int index
                anchors.fill: frame
                anchors.margins: -index - 1
                radius: frame.radius + index + 1
                color: "transparent"
                border.width: 1
                border.color: Qt.rgba(0, 0, 0, (5 - index) * 0.038)
            }
        }
        Rectangle {
            id: frame
            anchors.fill: parent
            anchors.margins: 5
            color: Qt.alpha(appPalette.window, DesktopAppearance.surfaceOpacity)
            radius: 8
            border.width: 1
            border.color: root.outline

            ColumnLayout {
                anchors.fill: parent
                anchors.margins: 10
                spacing: 4

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 7
                    Kirigami.Icon {
                        Layout.preferredWidth: 18
                        Layout.preferredHeight: 18
                        source: root.historyOpen ? "view-calendar-day-symbolic" : "view-task-symbolic"
                        isMask: true
                        color: root.ink
                    }
                    PC.Label {
                        Layout.fillWidth: true
                        text: root.historyOpen ? "Historial" : "Hoy"
                        font.weight: Font.DemiBold
                        font.pointSize: Kirigami.Theme.defaultFont.pointSize + 2
                        color: root.ink
                    }
                    Rectangle {
                        implicitWidth: countLabel.implicitWidth + 12
                        implicitHeight: countLabel.implicitHeight + 4
                        radius: 5
                        color: Qt.alpha(appPalette.base, 0.7)
                        PC.Label {
                            id: countLabel
                            anchors.centerIn: parent
                            text: root.completed + "/" + taskModel.count
                            font: Kirigami.Theme.smallFont
                            color: root.ink
                            Accessible.name: root.completed + " de " + taskModel.count + " completadas"
                        }
                    }
                    IconButton {
                        text: root.historyOpen ? "Volver a hoy" : "Abrir historial"
                        icon.name: root.historyOpen ? "edit-undo-symbolic" : "view-calendar-day-symbolic"
                        icon.color: root.ink
                        onClicked: root.switchView()
                    }
                }
                Rectangle {
                    Layout.fillWidth: true
                    implicitHeight: 1
                    color: root.outline
                }
                StackLayout {
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    currentIndex: root.historyOpen ? 1 : 0
                    TodayView {
                        store: taskStore
                        tasks: taskModel
                        ink: root.ink
                        accent: root.accent
                        outline: root.outline
                        fieldColor: Qt.alpha(appPalette.base, 0.6)
                        onTypingChanged: root.typing = typing
                    }
                    HistoryView {
                        store: taskStore
                        tasks: taskModel
                        ink: root.ink
                        accent: root.accent
                        selectionText: appPalette.highlightedText
                        selectedDay: root.historyDay || root.today
                        today: root.today
                        onDaySelected: day => root.historyDay = day
                        onExported: root.message = "Archivo Markdown guardado."
                    }
                }
                RowLayout {
                    visible: root.message.length > 0
                    Layout.fillWidth: true
                    PC.Label {
                        Layout.fillWidth: true
                        text: root.message
                        color: root.ink
                        textFormat: Text.PlainText
                        wrapMode: Text.Wrap
                        maximumLineCount: 3
                        elide: Text.ElideRight
                        font: Kirigami.Theme.smallFont
                    }
                    IconButton {
                        text: "Cerrar mensaje"
                        icon.name: "dialog-close-symbolic"
                        onClicked: root.message = ""
                    }
                }
            }
        }
    }
}
