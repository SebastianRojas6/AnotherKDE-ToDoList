pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Controls as QQC
import QtQuick.Dialogs as Dialogs
import QtQuick.Layouts
import QtCore
import org.kde.plasma.components as PC
import "dates.js" as Dates

ColumnLayout {
    id: page
    required property TaskStore store
    required property var tasks
    required property color ink
    required property color accent
    required property color selectionText
    required property string selectedDay
    required property string today
    property bool choosingDay: false
    signal daySelected(string day)
    signal exported()
    spacing: 3

    function moveDay(offset: int): void {
        const date = Dates.atNoon(selectedDay);
        date.setDate(date.getDate() + offset);
        daySelected(Dates.iso(date));
    }

    onVisibleChanged: {
        if (!visible) {
            choosingDay = false;
        }
    }

    RowLayout {
        visible: !page.choosingDay
        Layout.fillWidth: true
        IconButton {
            text: "Día anterior"
            icon.name: "go-previous-symbolic"
            icon.color: page.ink
            onClicked: page.moveDay(-1)
        }
        PC.ToolButton {
            Layout.fillWidth: true
            text: Qt.locale().toString(Dates.atNoon(page.selectedDay), "d MMM yyyy")
            Accessible.name: "Elegir fecha: " + text
            onClicked: page.choosingDay = true
        }
        IconButton {
            text: "Día siguiente"
            icon.name: "go-next-symbolic"
            icon.color: page.ink
            enabled: page.selectedDay < page.today
            onClicked: page.moveDay(1)
        }
    }
    TaskList {
        visible: !page.choosingDay
        Layout.fillHeight: true
        Layout.fillWidth: true
        model: page.tasks
        ink: page.ink
        editable: false
    }
    PC.ToolButton {
        visible: !page.choosingDay
        Layout.alignment: Qt.AlignRight
        text: "Exportar Markdown"
        icon.name: "document-export-symbolic"
        icon.width: 16
        icon.height: 16
        onClicked: {
            saveDialog.exportDay = page.selectedDay;
            saveDialog.currentFolder = saveDialog.destinationFolder;
            const folder = saveDialog.currentFolder.toString();
            saveDialog.selectedFile = folder.replace(/\/$/, "") + "/" + page.selectedDay + ".md";
            saveDialog.open();
        }
    }
    Loader {
        active: page.choosingDay
        visible: active
        Layout.fillWidth: true
        Layout.fillHeight: true
        sourceComponent: ColumnLayout {
            id: picker
            property date shownMonth: Dates.atNoon(page.selectedDay.slice(0, 7) + "-01")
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
                    text: "Mes anterior"
                    icon.name: "go-previous-symbolic"
                    icon.color: page.ink
                    onClicked: picker.moveMonth(-1)
                }
                PC.Label {
                    Layout.fillWidth: true
                    horizontalAlignment: Text.AlignHCenter
                    text: Qt.locale().toString(picker.shownMonth, "MMMM yyyy")
                    color: page.ink
                    elide: Text.ElideRight
                }
                IconButton {
                    text: "Mes siguiente"
                    icon.name: "go-next-symbolic"
                    icon.color: page.ink
                    enabled: Dates.iso(picker.shownMonth).slice(0, 7) < page.today.slice(0, 7)
                    onClicked: picker.moveMonth(1)
                }
                IconButton {
                    text: "Cerrar calendario"
                    icon.name: "dialog-close-symbolic"
                    icon.color: page.ink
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
                    text: model.shortName
                    color: page.ink
                    font.pixelSize: 10
                    opacity: 0.75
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
                delegate: PC.ToolButton {
                    id: dayButton
                    required property var model
                    readonly property bool inMonth: model.month === monthGrid.month
                    readonly property string isoDay: Dates.iso(new Date(model.year, model.month, model.day, 12))
                    readonly property bool selected: isoDay === page.selectedDay
                    opacity: inMonth ? 1 : 0
                    enabled: inMonth && isoDay <= page.today
                    text: String(model.day)
                    Accessible.name: Qt.locale().toString(Dates.atNoon(isoDay), Locale.LongFormat)
                    padding: 0
                    font.weight: selected ? Font.Bold : Font.Normal
                    contentItem: Text {
                        text: dayButton.text
                        color: dayButton.selected ? page.selectionText : page.ink
                        opacity: dayButton.enabled ? 1 : 0.45
                        font: dayButton.font
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    background: Rectangle {
                        radius: 4
                        color: dayButton.selected ? page.accent
                             : dayButton.hovered || dayButton.visualFocus ? Qt.alpha(page.ink, 0.16) : "transparent"
                    }
                    onClicked: {
                        page.daySelected(isoDay);
                        page.choosingDay = false;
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
