pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import QtQuick.Controls as QQC
import org.kde.plasma.components as PC

ListView {
    id: list
    required property color ink
    required property bool editable
    signal toggleRequested(double taskId, bool done)
    signal editRequested(double taskId, string title)
    signal deleteRequested(double taskId)
    clip: true
    boundsBehavior: Flickable.StopAtBounds
    PC.ScrollBar.vertical: PC.ScrollBar { id: scrollbar }

    PC.Label {
        anchors.centerIn: parent
        visible: list.count === 0
        text: list.editable ? "Tu lista está en blanco." : "Sin tareas ese día."
        color: list.ink
        opacity: 0.78
    }

    delegate: RowLayout {
        id: row
        required property double taskId
        required property string title
        required property bool done
        width: list.width - (scrollbar.size < 1 ? scrollbar.implicitWidth : 0)
        spacing: 2
        HoverHandler { id: hover }

        PC.CheckBox {
            id: checkbox
            Layout.fillWidth: true
            Layout.minimumWidth: 0
            Layout.minimumHeight: 27
            text: row.title
            checked: row.done
            checkable: list.editable
            focusPolicy: list.editable ? Qt.StrongFocus : Qt.NoFocus
            font.strikeout: checked
            Accessible.name: text
            // The database is the source of truth, including a failed write.
            nextCheckState: () => checked ? Qt.Checked : Qt.Unchecked
            onClicked: {
                if (list.editable) {
                    list.toggleRequested(row.taskId, !row.done);
                }
            }
            contentItem: Text {
                id: taskTitle
                leftPadding: checkbox.indicator.width + 7
                text: checkbox.text
                textFormat: Text.PlainText
                font: checkbox.font
                color: list.ink
                opacity: checkbox.checked ? 0.68 : 1
                verticalAlignment: Text.AlignVCenter
                wrapMode: Text.Wrap
                maximumLineCount: 2
                elide: Text.ElideRight
            }
            PC.ToolTip.text: text
            PC.ToolTip.visible: hovered && taskTitle.truncated
        }
        IconButton {
            id: actions
            visible: list.editable
            opacity: hover.hovered || visualFocus || menu.opened ? 1 : 0
            text: "Opciones de " + row.title
            icon.name: "view-more-symbolic"
            icon.color: list.ink
            onClicked: menu.popup()

            QQC.Menu {
                id: menu
                QQC.MenuItem {
                    text: "Editar"
                    icon.name: "document-edit"
                    onTriggered: list.editRequested(row.taskId, row.title)
                }
                QQC.MenuItem {
                    text: "Eliminar"
                    icon.name: "edit-delete"
                    onTriggered: list.deleteRequested(row.taskId)
                }
            }
        }
    }
}
