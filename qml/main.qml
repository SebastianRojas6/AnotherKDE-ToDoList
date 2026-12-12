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
    width: 300
    height: 300
    preferredRepresentation: fullRepresentation
    Plasmoid.backgroundHints: PlasmaCore.Types.NoBackground
    Plasmoid.status: typing ? PlasmaCore.Types.AcceptingInputStatus : PlasmaCore.Types.ActiveStatus

    property bool typing: false
    property bool historyOpen: false
    property bool syncOpen: false
    property string historyDay: ""
    readonly property string today: Dates.iso(clock.dateTime)
    readonly property string displayedDay: historyOpen ? historyDay : today
    readonly property int completed: completedModel.count
    property string message: ""
    property bool messageIsError: false
    property bool messageShown: false
    property bool ready: false

    // Read the theme here: attached Kirigami.Theme needs an item to inherit from.
    readonly property color positiveColor: Kirigami.Theme.positiveTextColor
    readonly property color negativeColor: Kirigami.Theme.negativeTextColor
    readonly property string fixedFamily: Kirigami.Theme.fixedWidthFont.family
    // KWin cannot blur behind a desktop widget, so the islands blur the desktop's wallpaper themselves.
    // Panels have no wallpaper, so there it stays null.
    readonly property Item wallpaper: (Plasmoid.containment?.wallpaperGraphicsObject as Item) ?? null

    function notify(text: string, isError: bool): void {
        message = text;
        messageIsError = isError;
        messageShown = true;
        if (isError) {
            hideMessage.stop();
        } else {
            hideMessage.restart();
        }
    }
    function shortDate(isoDay: string, format: string): string {
        return Qt.locale().toString(Dates.atNoon(isoDay), format).replace(/\./g, "").toUpperCase();
    }
    function updateTaskModel(model: ListModel, rows: var): void {
        // Rows are ordered by task ID. Keep delegates for tasks that stay in the list.
        let index = 0;
        for (const task of rows) {
            while (index < model.count && model.get(index).taskId < task.taskId) {
                model.remove(index);
            }
            if (index < model.count && model.get(index).taskId === task.taskId) {
                model.set(index, task);
            } else {
                model.insert(index, task);
            }
            ++index;
        }
        if (index < model.count) {
            model.remove(index, model.count - index);
        }
    }
    function refresh(): void {
        if (!ready || !displayedDay.length) {
            return;
        }
        const rows = taskStore.tasksForDay(displayedDay);
        updateTaskModel(taskModel, rows);
        updateTaskModel(pendingModel, rows.filter(task => !task.done));
        updateTaskModel(completedModel, rows.filter(task => task.done));
    }
    function switchView(): void {
        messageShown = false;
        if (syncOpen) {
            syncOpen = false;
            return;
        }
        if (!historyOpen) {
            historyDay = today;
        }
        historyOpen = !historyOpen;
    }

    PlasmaClock.Clock { id: clock; trackSeconds: false }
    SystemPalette { id: appPalette }
    PanelStyle {
        id: panelStyle
        ink: appPalette.text
        highlight: appPalette.highlight
        highlightedText: appPalette.highlightedText
        positive: root.positiveColor
        negative: root.negativeColor
        surfaceOpacity: DesktopAppearance.surfaceOpacity
        fallbackMono: root.fixedFamily
        wallpaper: root.wallpaper
    }
    Timer {
        id: hideMessage
        interval: 4000
        onTriggered: root.messageShown = false
    }
    ListModel { id: taskModel }
    ListModel { id: pendingModel }
    ListModel { id: completedModel }
    TaskStore {
        id: taskStore
        onChanged: Qt.callLater(root.refresh)
        onErrorOccurred: message => root.notify(message, true)
    }
    SyncClient {
        id: syncClient
        store: taskStore
        onNotice: (text, isError) => root.notify(text, isError)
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
        Layout.minimumWidth: 240
        Layout.minimumHeight: 220
        Layout.preferredWidth: 300
        Layout.preferredHeight: 300

        ColumnLayout {
            anchors.fill: parent
            // Room for the island shadows.
            anchors.margins: 5
            spacing: panelStyle.gap

            Island {
                look: panelStyle
                Layout.fillWidth: true
                Layout.preferredHeight: 36
                padding: 4

                RowLayout {
                    anchors.fill: parent
                    spacing: 6
                    IconButton {
                        visible: root.historyOpen || root.syncOpen
                        look: panelStyle
                        text: root.syncOpen && root.historyOpen ? "Volver al historial" : "Volver a hoy"
                        icon.name: "edit-undo-symbolic"
                        onClicked: root.switchView()
                    }
                    Kirigami.Icon {
                        visible: !root.historyOpen && !root.syncOpen
                        Layout.leftMargin: 5
                        implicitWidth: 18
                        implicitHeight: 18
                        source: "view-task-symbolic"
                        isMask: true
                        color: panelStyle.tint
                    }
                    PC.Label {
                        text: root.syncOpen ? "NUBE" : root.historyOpen ? root.shortDate(root.displayedDay, "d MMM yyyy") : "HOY"
                        font.family: panelStyle.monoFamily
                        font.weight: Font.DemiBold
                        font.pointSize: Kirigami.Theme.defaultFont.pointSize + 1
                        font.letterSpacing: 1
                        color: panelStyle.tint
                        Accessible.name: root.syncOpen ? "Sincronización" : root.historyOpen
                            ? "Historial, " + Qt.locale().toString(Dates.atNoon(root.displayedDay), Locale.LongFormat)
                            : "Hoy"
                    }
                    Item {
                        Layout.fillWidth: true
                    }
                    ProgressMeter {
                        visible: !root.syncOpen && total > 0
                        look: panelStyle
                        done: root.completed
                        total: taskModel.count
                    }
                    IconButton {
                        visible: !root.syncOpen
                        look: panelStyle
                        text: syncClient.state === SyncClient.Failed ? "Sincronización: " + syncClient.message
                            : syncClient.signedIn ? "Sincronización" : "Sincronizar con el celular"
                        icon.name: syncClient.state === SyncClient.Failed ? "state-error-symbolic"
                                 : syncClient.state === SyncClient.Working ? "state-sync-symbolic" : "cloudstatus-symbolic"
                        icon.color: syncClient.state === SyncClient.Failed ? panelStyle.negative
                                  : syncClient.signedIn ? panelStyle.tint : panelStyle.muted
                        onClicked: {
                            root.messageShown = false;
                            root.syncOpen = true;
                        }
                    }
                    IconButton {
                        visible: !root.historyOpen
                        look: panelStyle
                        text: "Abrir historial"
                        icon.name: "view-calendar-day-symbolic"
                        onClicked: root.switchView()
                    }
                    IconButton {
                        visible: root.historyOpen && !root.syncOpen
                        look: panelStyle
                        text: "Exportar Markdown"
                        icon.name: "document-export-symbolic"
                        onClicked: historyView.openExport()
                    }
                }
            }
            StackLayout {
                Layout.fillWidth: true
                Layout.fillHeight: true
                currentIndex: root.syncOpen ? 2 : root.historyOpen ? 1 : 0
                TodayView {
                    id: todayView
                    look: panelStyle
                    store: taskStore
                    pendingTasks: pendingModel
                    completedTasks: completedModel
                    onTypingChanged: root.typing = typing || syncView.typing
                }
                HistoryView {
                    id: historyView
                    look: panelStyle
                    store: taskStore
                    tasks: taskModel
                    selectedDay: root.historyDay || root.today
                    today: root.today
                    onDaySelected: day => root.historyDay = day
                    onExported: root.notify("Archivo Markdown guardado.", false)
                }
                SyncView {
                    id: syncView
                    look: panelStyle
                    sync: syncClient
                    onTypingChanged: root.typing = typing || todayView.typing
                }
            }
        }

        // Messages float over the header so they never cover the task entry.
        Island {
            look: panelStyle
            z: 1
            anchors.left: parent.left
            anchors.right: parent.right
            anchors.top: parent.top
            anchors.margins: 5
            height: Math.max(36, messageRow.implicitHeight + 2 * padding)
            padding: 4
            opacity: root.messageShown ? 1 : 0
            visible: opacity > 0
            Behavior on opacity {
                NumberAnimation { duration: Kirigami.Units.longDuration }
            }

            RowLayout {
                id: messageRow
                anchors.fill: parent
                spacing: 6
                Kirigami.Icon {
                    Layout.leftMargin: 5
                    implicitWidth: 16
                    implicitHeight: 16
                    source: root.messageIsError ? "dialog-error-symbolic" : "dialog-ok-symbolic"
                    isMask: true
                    color: root.messageIsError ? panelStyle.negative : panelStyle.positive
                }
                PC.Label {
                    Layout.fillWidth: true
                    text: root.message
                    color: panelStyle.ink
                    textFormat: Text.PlainText
                    wrapMode: Text.Wrap
                    maximumLineCount: 3
                    elide: Text.ElideRight
                    font: Kirigami.Theme.smallFont
                }
                IconButton {
                    look: panelStyle
                    text: "Cerrar mensaje"
                    icon.name: "dialog-close-symbolic"
                    onClicked: root.messageShown = false
                }
            }
        }
    }
}
