pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import org.kde.plasma.components as PC

ColumnLayout {
    id: page
    required property TaskStore store
    required property var tasks
    required property color ink
    required property color accent
    required property color outline
    required property color fieldColor
    readonly property bool typing: visible && entry.activeFocus
    property double editingId: -1
    spacing: 4

    function finishEditing(): void {
        editingId = -1;
        entry.clear();
    }
    function save(): void {
        if (!entry.text.trim().length) {
            return;
        }
        const saved = editingId < 0 ? store.addTask(entry.text) : store.renameTask(editingId, entry.text);
        if (saved) {
            finishEditing();
            entry.forceActiveFocus();
        }
    }

    TaskList {
        Layout.fillHeight: true
        Layout.fillWidth: true
        model: page.tasks
        ink: page.ink
        editable: true
        onToggleRequested: (id, done) => page.store.setDone(id, done)
        onEditRequested: (id, title) => {
            page.editingId = id;
            entry.text = title;
            entry.forceActiveFocus();
            entry.selectAll();
        }
        onDeleteRequested: id => {
            if (page.store.deleteTask(id) && page.editingId === id) {
                page.finishEditing();
            }
        }
    }
    RowLayout {
        Layout.fillWidth: true
        spacing: 3
        PC.TextField {
            id: entry
            Layout.fillWidth: true
            Layout.minimumWidth: 30
            implicitWidth: 120
            implicitHeight: 29
            leftPadding: 7
            rightPadding: 7
            placeholderText: page.editingId < 0 ? "Añadir tarea…" : "Editar tarea…"
            Accessible.name: placeholderText
            color: page.ink
            placeholderTextColor: Qt.alpha(page.ink, 0.69)
            background: Rectangle {
                radius: 5
                color: page.fieldColor
                border.color: entry.activeFocus ? page.accent : page.outline
            }
            onAccepted: page.save()
            Keys.onEscapePressed: page.finishEditing()
        }
        IconButton {
            visible: page.editingId >= 0
            text: "Cancelar edición"
            icon.name: "dialog-cancel-symbolic"
            icon.color: page.ink
            onClicked: page.finishEditing()
        }
        IconButton {
            text: page.editingId < 0 ? "Añadir tarea" : "Guardar cambios"
            icon.name: page.editingId < 0 ? "list-add-symbolic" : "dialog-ok-apply-symbolic"
            icon.color: page.ink
            onClicked: {
                if (entry.text.trim().length) {
                    page.save();
                } else {
                    entry.forceActiveFocus();
                }
            }
        }
    }
}
