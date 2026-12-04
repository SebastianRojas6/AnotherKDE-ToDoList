pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls as QQC
import QtQuick.Dialogs as Dialogs
import QtQuick.Layouts
import QtQuick.Templates as T
import QtCore
import org.kde.kirigami as Kirigami
import org.kde.plasma.components as PC
import "dates.js" as Dates

ColumnLayout {
    id: page
    required property PanelStyle look
    required property TaskStore store
    required property var tasks
    required property string selectedDay
    required property string today
    property bool choosingDay: false
    // Bumped on every database change.
    property int revision: 0
    signal daySelected(string day)
    signal exported()
    spacing: look.gap

    // Pass revision from a binding so it reads the summaries again after each change.
    function summarize(from: string, to: string, revision: int): var {
        const days = {};
        for (const row of store.daySummaries(from, to)) {
            days[row.day] = row;
        }
        return days;
    }
    function openExport(): void {
        saveDialog.exportDay = selectedDay;
        saveDialog.currentFolder = saveDialog.destinationFolder;
        const folder = saveDialog.currentFolder.toString();
        saveDialog.selectedFile = folder.replace(/\/$/, "") + "/" + selectedDay + ".md";
        saveDialog.open();
    }

    onVisibleChanged: {
        if (!visible) {
            choosingDay = false;
        }
    }
    Connections {
        target: page.store
        function onChanged(): void {
            page.revision++;
        }
    }

    Island {
        visible: !page.choosingDay
        look: page.look
        Layout.fillWidth: true
        Layout.preferredHeight: strip.implicitHeight + 2 * padding
        padding: 4
        WeekStrip {
            id: strip
            anchors.fill: parent
            look: page.look
            selectedDay: page.selectedDay
            today: page.today
            summaries: page.visible ? page.summarize(strip.days[0], strip.days[6], page.revision) : ({})
            onDaySelected: day => page.daySelected(day)
            onMonthRequested: page.choosingDay = true
        }
    }
    Island {
        visible: !page.choosingDay
        look: page.look
        Layout.fillWidth: true
        Layout.fillHeight: true
        padding: 5
        TaskList {
            anchors.fill: parent
            look: page.look
            model: page.tasks
            editable: false
        }
    }
    Island {
        visible: page.choosingDay
        look: page.look
        Layout.fillWidth: true
        Layout.fillHeight: true
        padding: 4
        Loader {
            anchors.fill: parent
            active: page.choosingDay
            sourceComponent: ColumnLayout {
                id: picker
                property date shownMonth: Dates.atNoon(page.selectedDay.slice(0, 7) + "-01")
                readonly property string firstDay: Dates.iso(shownMonth)
                readonly property string lastDay: Dates.iso(new Date(shownMonth.getFullYear(), shownMonth.getMonth() + 1, 0, 12))
                readonly property var summaries: page.summarize(firstDay, lastDay, page.revision)
                spacing: 1

                function moveMonth(step: int): void {
                    const date = new Date(shownMonth);
                    date.setMonth(date.getMonth() + step);
                    shownMonth = date;
                }

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 1
                    IconButton {
                        look: page.look
                        text: "Mes anterior"
                        icon.name: "go-previous-symbolic"
                        onClicked: picker.moveMonth(-1)
                    }
                    PC.Label {
                        Layout.fillWidth: true
                        horizontalAlignment: Text.AlignHCenter
                        text: Qt.locale().toString(picker.shownMonth, "MMMM yyyy").toUpperCase()
                        font.family: page.look.monoFamily
                        font.letterSpacing: 1
                        color: page.look.tint
                        elide: Text.ElideRight
                    }
                    IconButton {
                        look: page.look
                        text: "Mes siguiente"
                        icon.name: "go-next-symbolic"
                        enabled: picker.firstDay.slice(0, 7) < page.today.slice(0, 7)
                        onClicked: picker.moveMonth(1)
                    }
                    IconButton {
                        look: page.look
                        text: "Cerrar calendario"
                        icon.name: "dialog-close-symbolic"
                        onClicked: page.choosingDay = false
                    }
                }
                QQC.DayOfWeekRow {
                    Layout.fillWidth: true
                    Layout.preferredHeight: 14
                    locale: Qt.locale()
                    spacing: 0
                    padding: 0
                    delegate: PC.Label {
                        required property var model
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                        text: model.narrowName.toUpperCase()
                        font.family: page.look.monoFamily
                        font.pixelSize: 10
                        color: page.look.muted
                    }
                }
                QQC.MonthGrid {
                    id: monthGrid
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    locale: Qt.locale()
                    month: picker.shownMonth.getMonth()
                    year: picker.shownMonth.getFullYear()
                    spacing: 0
                    delegate: T.AbstractButton {
                        id: dayButton
                        required property var model
                        readonly property bool inMonth: model.month === monthGrid.month
                        readonly property string isoDay: Dates.iso(new Date(model.year, model.month, model.day, 12))
                        readonly property bool selected: isoDay === page.selectedDay
                        opacity: inMonth ? 1 : 0
                        enabled: inMonth && isoDay <= page.today
                        hoverEnabled: true
                        padding: 0
                        text: String(model.day)
                        Accessible.name: Qt.locale().toString(Dates.atNoon(isoDay), Locale.LongFormat)
                        onClicked: {
                            page.daySelected(isoDay);
                            page.choosingDay = false;
                        }
                        background: Rectangle {
                            radius: 5
                            color: dayButton.selected ? page.look.accent
                                 : dayButton.hovered || dayButton.visualFocus ? page.look.hover : "transparent"
                        }
                        contentItem: Item {
                            Text {
                                anchors.centerIn: parent
                                anchors.verticalCenterOffset: -2
                                text: dayButton.text
                                font.family: page.look.monoFamily
                                font.pointSize: Kirigami.Theme.smallFont.pointSize
                                font.weight: dayButton.isoDay === page.today ? Font.Bold : Font.Normal
                                color: dayButton.selected ? page.look.accentText
                                     : dayButton.isoDay === page.today ? page.look.tint : page.look.ink
                                opacity: dayButton.enabled ? 1 : 0.4
                            }
                            DayDot {
                                anchors.horizontalCenter: parent.horizontalCenter
                                anchors.bottom: parent.bottom
                                anchors.bottomMargin: 1
                                implicitWidth: 4
                                implicitHeight: 4
                                look: page.look
                                summary: picker.summaries[dayButton.isoDay]
                            }
                        }
                    }
                }
            }
        }
    }
    Dialogs.FileDialog {
        id: saveDialog
        property string exportDay
        property url destinationFolder: StandardPaths.writableLocation(StandardPaths.DocumentsLocation)
        title: "Exportar tareas a Markdown"
        fileMode: Dialogs.FileDialog.SaveFile
        nameFilters: ["Markdown (*.md)"]
        defaultSuffix: "md"
        onAccepted: {
            if (page.store.exportMarkdown(exportDay, selectedFile)) {
                destinationFolder = currentFolder;
                page.exported();
            }
        }
    }
}
