pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import QtQuick.Templates as T
import org.kde.kirigami as Kirigami
import org.kde.plasma.components as PC

ColumnLayout {
    id: page
    required property PanelStyle look
    required property TaskStore store
    required property ListModel pendingTasks
    required property ListModel completedTasks
    readonly property bool typing: visible && (entry.activeFocus || editingId >= 0)
    property double editingId: -1
    property bool completedExpanded: false
    spacing: look.gap

    function add(): void {
        if (entry.text.trim().length && store.addTask(entry.text)) {
            entry.clear();
        }
        entry.forceActiveFocus();
    }
    function finishEditing(): void {
        editingId = -1;
    }
    function rename(id: double, title: string): void {
        store.renameTask(id, title);
        finishEditing();
    }
    function removeTask(id: double): void {
        if (store.deleteTask(id) && editingId === id) {
            finishEditing();
        }
    }
    onVisibleChanged: {
        if (!visible) {
            completedExpanded = false;
            finishEditing();
        }
    }

    Island {
        look: page.look
        Layout.fillWidth: true
        Layout.fillHeight: true
        padding: 5

        // One scroll area for both sections, so neither is squeezed into a single row.
        Flickable {
            id: scroller
            anchors.fill: parent
            clip: true
            contentWidth: width
            contentHeight: sections.implicitHeight
            boundsBehavior: Flickable.StopAtBounds
            PC.ScrollBar.vertical: PC.ScrollBar { id: scrollbar }

            NumberAnimation {
                id: scrollAnimation
                target: scroller
                property: "contentY"
                duration: Kirigami.Units.longDuration
                easing.type: Easing.OutCubic
            }
            function reveal(item: Item): void {
                scrollAnimation.to = Math.max(0, Math.min(item.y, contentHeight - height));
                scrollAnimation.restart();
            }

            ColumnLayout {
                id: sections
                width: scroller.width - (scrollbar.size < 1 ? scrollbar.implicitWidth : 0)
                spacing: 2

                PC.Label {
                    visible: pendingList.count > 0 || completedList.count > 0
                    leftPadding: 8
                    text: "PENDIENTES"
                    font.family: page.look.monoFamily
                    font.pointSize: Kirigami.Theme.smallFont.pointSize
                    font.letterSpacing: 1
                    color: page.look.muted
                }
                TaskList {
                    id: pendingList
                    Layout.fillWidth: true
                    // With no tasks at all, the empty message is centered in the whole island.
                    Layout.preferredHeight: count > 0 ? contentHeight : completedList.count > 0 ? 40 : scroller.height
                    scrollable: false
                    look: page.look
                    model: page.pendingTasks
                    editable: true
                    editingId: page.editingId
                    emptyIcon: completedList.count > 0 ? "object-select-symbolic" : "view-task-symbolic"
                    emptyText: completedList.count > 0 ? "No quedan tareas pendientes." : "Tu lista está en blanco."
                    onToggleRequested: (id, done) => page.store.setDone(id, done)
                    onEditRequested: id => page.editingId = id
                    onEditFinished: page.finishEditing()
                    onRenameRequested: (id, title) => page.rename(id, title)
                    onDeleteRequested: id => page.removeTask(id)
                }
                T.AbstractButton {
                    id: completedToggle
                    visible: completedList.count > 0
                    Layout.fillWidth: true
                    implicitHeight: 26
                    leftPadding: 7
                    hoverEnabled: true
                    focusPolicy: Qt.StrongFocus
                    Accessible.name: (page.completedExpanded ? "Ocultar" : "Mostrar") + " tareas terminadas (" + completedList.count + ")"
                    onClicked: {
                        page.completedExpanded = !page.completedExpanded;
                        if (page.completedExpanded) {
                            Qt.callLater(scroller.reveal, completedToggle);
                        }
                    }
                    background: Rectangle {
                        radius: 6
                        color: completedToggle.down ? page.look.pressed : completedToggle.hovered ? page.look.hover : "transparent"
                        border.width: completedToggle.visualFocus ? 1 : 0
                        border.color: page.look.tint
                    }
                    contentItem: RowLayout {
                        spacing: 6
                        Kirigami.Icon {
                            implicitWidth: 14
                            implicitHeight: 14
                            source: "go-next-symbolic"
                            isMask: true
                            color: page.look.tint
                            rotation: page.completedExpanded ? 90 : 0
                            Behavior on rotation {
                                NumberAnimation { duration: Kirigami.Units.shortDuration }
                            }
                        }
                        PC.Label {
                            Layout.fillWidth: true
                            text: "TERMINADAS · " + completedList.count
                            font.family: page.look.monoFamily
                            font.pointSize: Kirigami.Theme.smallFont.pointSize
                            font.letterSpacing: 1
                            color: page.look.muted
                        }
                    }
                }
                TaskList {
                    id: completedList
                    visible: page.completedExpanded && count > 0
                    Layout.fillWidth: true
                    Layout.preferredHeight: contentHeight
                    scrollable: false
                    look: page.look
                    model: page.completedTasks
                    editable: true
                    editingId: page.editingId
                    onToggleRequested: (id, done) => page.store.setDone(id, done)
                    onEditRequested: id => page.editingId = id
                    onEditFinished: page.finishEditing()
                    onRenameRequested: (id, title) => page.rename(id, title)
                    onDeleteRequested: id => page.removeTask(id)
                    onCountChanged: {
                        if (count === 0) {
                            page.completedExpanded = false;
                        }
                    }
                }
            }
        }
    }
    RowLayout {
        Layout.fillWidth: true
        spacing: page.look.gap

        Island {
            look: page.look
            focused: entry.activeFocus
            Layout.fillWidth: true
            Layout.preferredHeight: 34
            padding: 2
            PC.TextField {
                id: entry
                anchors.fill: parent
                leftPadding: 9
                rightPadding: 9
                placeholderText: "Añadir tarea…"
                Accessible.name: placeholderText
                color: page.look.ink
                placeholderTextColor: page.look.muted
                background: Item {}
                onAccepted: page.add()
                Keys.onEscapePressed: clear()
            }
        }
        Island {
            look: page.look
            Layout.preferredWidth: 34
            Layout.preferredHeight: 34
            padding: 3
            IconButton {
                anchors.fill: parent
                look: page.look
                text: "Añadir tarea"
                icon.name: "list-add-symbolic"
                onClicked: page.add()
            }
        }
    }
}
