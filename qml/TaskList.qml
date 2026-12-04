pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import QtQuick.Controls as QQC
import org.kde.kirigami as Kirigami
import org.kde.plasma.components as PC

ListView {
    id: list
    required property PanelStyle look
    required property bool editable
    property string emptyText: "Sin tareas ese día."
    property string emptyIcon: "view-calendar-day-symbolic"
    // A list inside a larger scroll area grows to fit its rows instead of scrolling.
    property bool scrollable: true
    // The task whose title is being edited in place, or -1.
    property double editingId: -1
    signal toggleRequested(double taskId, bool done)
    signal editRequested(double taskId)
    signal editFinished()
    signal renameRequested(double taskId, string title)
    signal deleteRequested(double taskId)
    clip: scrollable
    interactive: scrollable
    spacing: 1
    boundsBehavior: Flickable.StopAtBounds
    PC.ScrollBar.vertical: PC.ScrollBar {
        id: scrollbar
        visible: list.scrollable
    }

    add: Transition {
        NumberAnimation { property: "opacity"; from: 0; to: 1; duration: Kirigami.Units.longDuration; easing.type: Easing.OutCubic }
        NumberAnimation { property: "scale"; from: 0.94; to: 1; duration: Kirigami.Units.longDuration; easing.type: Easing.OutCubic }
    }
    remove: Transition {
        NumberAnimation { property: "opacity"; to: 0; duration: Kirigami.Units.shortDuration }
    }
    displaced: Transition {
        NumberAnimation { property: "y"; duration: Kirigami.Units.longDuration; easing.type: Easing.OutCubic }
        // Finish an add or remove animation that a later change interrupted.
        NumberAnimation { properties: "opacity,scale"; to: 1; duration: Kirigami.Units.shortDuration }
    }

    ColumnLayout {
        parent: list
        anchors.centerIn: parent
        width: parent.width - 16
        visible: list.count === 0
        spacing: 4
        Kirigami.Icon {
            Layout.alignment: Qt.AlignHCenter
            implicitWidth: 22
            implicitHeight: 22
            visible: list.height > 64
            source: list.emptyIcon
            isMask: true
            color: list.look.muted
        }
        PC.Label {
            Layout.fillWidth: true
            horizontalAlignment: Text.AlignHCenter
            wrapMode: Text.Wrap
            text: list.emptyText
            color: list.look.muted
        }
    }

    delegate: Item {
        id: row
        required property double taskId
        required property string title
        required property bool done
        readonly property bool editing: list.editingId === taskId
        width: list.width - (list.scrollable && scrollbar.size < 1 ? scrollbar.implicitWidth : 0)
        implicitHeight: Math.max(30, content.implicitHeight + 4)
        Component.onDestruction: {
            if (editing) {
                list.editFinished();
            }
        }
        HoverHandler { id: hover }

        Rectangle {
            anchors.fill: parent
            radius: 6
            color: list.editable && (hover.hovered || menu.opened) ? list.look.hover : "transparent"
            Behavior on color {
                ColorAnimation { duration: Kirigami.Units.shortDuration }
            }
        }
        RowLayout {
            id: content
            anchors.fill: parent
            anchors.leftMargin: 2
            anchors.rightMargin: 2
            spacing: 4

            TaskCheck {
                id: check
                Layout.alignment: Qt.AlignTop
                Layout.topMargin: Math.max(0, (Math.min(row.height, 30) - height) / 2)
                look: list.look
                done: row.done
                interactive: list.editable
                Accessible.name: row.title
                onClicked: list.toggleRequested(row.taskId, !row.done)
                Keys.onPressed: event => {
                    if (event.key === Qt.Key_F2 && list.editable) {
                        list.editRequested(row.taskId);
                        event.accepted = true;
                    }
                }
            }
            Text {
                id: titleText
                visible: !row.editing
                Layout.fillWidth: true
                Layout.minimumWidth: 0
                text: row.title
                textFormat: Text.PlainText
                font.strikeout: row.done
                color: list.look.ink
                opacity: row.done ? 0.55 : 1
                verticalAlignment: Text.AlignVCenter
                wrapMode: Text.Wrap
                maximumLineCount: 2
                elide: Text.ElideRight
                Behavior on opacity {
                    NumberAnimation { duration: Kirigami.Units.longDuration }
                }
                HoverHandler { id: titleHover }
                TapHandler {
                    enabled: list.editable
                    onDoubleTapped: list.editRequested(row.taskId)
                }
                PC.ToolTip.text: row.title
                PC.ToolTip.visible: titleHover.hovered && titleText.truncated
            }
            Loader {
                active: row.editing
                visible: active
                Layout.fillWidth: true
                Layout.minimumWidth: 0
                sourceComponent: PC.TextField {
                    id: field
                    property bool closing: false
                    implicitHeight: 26
                    leftPadding: 6
                    rightPadding: 6
                    text: row.title
                    color: list.look.ink
                    Accessible.name: "Editar " + row.title
                    background: Rectangle {
                        radius: 5
                        color: Qt.alpha(list.look.ink, 0.06)
                        border.width: 1
                        border.color: Qt.alpha(list.look.tint, 0.7)
                    }
                    // Enter or losing focus saves a changed title; Escape keeps the old one.
                    function close(save: bool, keepFocus: bool): void {
                        if (closing) {
                            return;
                        }
                        closing = true;
                        if (keepFocus) {
                            check.forceActiveFocus();
                        }
                        const changed = text.trim().length > 0 && text.trim() !== row.title;
                        if (save && changed) {
                            list.renameRequested(row.taskId, text);
                        } else {
                            list.editFinished();
                        }
                    }
                    Component.onCompleted: {
                        forceActiveFocus();
                        selectAll();
                    }
                    onAccepted: close(true, true)
                    onActiveFocusChanged: {
                        if (!activeFocus) {
                            close(true, false);
                        }
                    }
                    Keys.onEscapePressed: close(false, true)
                }
            }
            IconButton {
                id: actions
                Layout.alignment: Qt.AlignTop
                look: list.look
                visible: list.editable && !row.editing
                opacity: hover.hovered || visualFocus || menu.opened ? 1 : 0
                text: "Opciones de " + row.title
                icon.name: "view-more-symbolic"
                onClicked: menu.popup()
                Behavior on opacity {
                    NumberAnimation { duration: Kirigami.Units.shortDuration }
                }

                QQC.Menu {
                    id: menu
                    property bool editPending: false
                    // Start editing once the menu has given focus back, or the editor would lose it at once.
                    onClosed: {
                        if (editPending) {
                            editPending = false;
                            Qt.callLater(list.editRequested, row.taskId);
                        }
                    }
                    QQC.MenuItem {
                        text: "Editar"
                        icon.name: "document-edit"
                        onTriggered: menu.editPending = true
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
}
