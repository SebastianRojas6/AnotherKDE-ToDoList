pragma ComponentBehavior: Bound

import QtQuick
import QtQuick.Layouts
import QtQuick.Templates as T
import org.kde.kirigami as Kirigami
import org.kde.plasma.components as PC

// Signs in to the shared copy that the Android app also reads.
ColumnLayout {
    id: page
    required property PanelStyle look
    required property SyncClient sync
    readonly property bool typing: visible && (urlField.activeFocus || keyField.activeFocus
                                               || emailField.activeFocus || passwordField.activeFocus)
    readonly property bool busy: sync.state === SyncClient.Working
    spacing: look.gap

    function since(moment: date): string {
        if (isNaN(moment.getTime())) {
            return "Todavía no se ha sincronizado.";
        }
        const minutes = Math.floor((Date.now() - moment.getTime()) / 60000);
        if (minutes < 1) {
            return "Sincronizado hace un momento.";
        }
        return minutes < 60 ? "Sincronizado hace " + minutes + " min."
                            : "Sincronizado a las " + Qt.locale().toString(moment, "HH:mm") + ".";
    }
    function submit(create: bool): void {
        if (create) {
            sync.signUp(urlField.text, keyField.text, emailField.text, passwordField.text);
        } else {
            sync.signIn(urlField.text, keyField.text, emailField.text, passwordField.text);
        }
    }

    onVisibleChanged: {
        if (visible) {
            urlField.text = sync.serverUrl;
            keyField.text = sync.apiKey;
            emailField.text = sync.email;
        }
        passwordField.text = "";
    }
    Connections {
        target: page.sync
        function onAccountChanged(): void {
            if (page.sync.signedIn) {
                passwordField.text = "";
            }
        }
    }
    // Refreshes "hace N min" while the view is open.
    Timer {
        id: clockTick
        property int tick: 0
        interval: 30000
        repeat: true
        running: page.visible && page.sync.signedIn
        onTriggered: tick++
    }

    component Field: Island {
        id: fieldIsland
        property alias text: input.text
        property alias placeholder: input.placeholderText
        property alias echoMode: input.echoMode
        property alias inputMethodHints: input.inputMethodHints
        readonly property alias input: input
        signal accepted()
        look: page.look
        focused: input.activeFocus
        Layout.fillWidth: true
        Layout.preferredHeight: 32
        padding: 2
        PC.TextField {
            id: input
            anchors.fill: parent
            leftPadding: 9
            rightPadding: 9
            enabled: !page.busy
            Accessible.name: placeholderText
            color: page.look.ink
            placeholderTextColor: page.look.muted
            background: Item {}
            onAccepted: fieldIsland.accepted()
        }
    }
    component TextButton: T.AbstractButton {
        id: textButton
        property bool primary: false
        Layout.fillWidth: true
        implicitHeight: 30
        hoverEnabled: true
        focusPolicy: Qt.StrongFocus
        enabled: !page.busy
        Accessible.name: text
        background: Rectangle {
            radius: 6
            color: textButton.primary ? Qt.alpha(page.look.accent, textButton.down ? 0.7 : textButton.hovered ? 1 : 0.85)
                 : textButton.down ? page.look.pressed : textButton.hovered ? page.look.hover : "transparent"
            border.width: textButton.visualFocus || !textButton.primary ? 1 : 0
            border.color: textButton.visualFocus ? page.look.tint : page.look.track
        }
        contentItem: PC.Label {
            text: textButton.text
            horizontalAlignment: Text.AlignHCenter
            verticalAlignment: Text.AlignVCenter
            font.family: page.look.monoFamily
            font.pointSize: Kirigami.Theme.smallFont.pointSize
            font.letterSpacing: 1
            color: textButton.primary ? page.look.accentText : page.look.tint
            opacity: textButton.enabled ? 1 : 0.5
        }
    }

    // Signed out: where the shared copy lives and which account to use.
    ColumnLayout {
        visible: !page.sync.signedIn
        Layout.fillWidth: true
        Layout.fillHeight: true
        spacing: page.look.gap

        Field {
            id: urlField
            placeholder: "URL del proyecto (https://….supabase.co)"
            inputMethodHints: Qt.ImhUrlCharactersOnly | Qt.ImhNoAutoUppercase
            onAccepted: keyField.input.forceActiveFocus()
        }
        Field {
            id: keyField
            placeholder: "Clave pública (anon / publishable)"
            inputMethodHints: Qt.ImhNoAutoUppercase | Qt.ImhNoPredictiveText
            onAccepted: emailField.input.forceActiveFocus()
        }
        Field {
            id: emailField
            placeholder: "Correo"
            inputMethodHints: Qt.ImhEmailCharactersOnly | Qt.ImhNoAutoUppercase
            onAccepted: passwordField.input.forceActiveFocus()
        }
        Field {
            id: passwordField
            placeholder: "Contraseña"
            echoMode: TextInput.Password
            onAccepted: page.submit(false)
        }
        Item {
            Layout.fillHeight: true
        }
        Island {
            look: page.look
            Layout.fillWidth: true
            Layout.preferredHeight: 38
            padding: 4
            RowLayout {
                anchors.fill: parent
                spacing: 4
                TextButton {
                    text: "CREAR CUENTA"
                    onClicked: page.submit(true)
                }
                TextButton {
                    primary: true
                    text: page.busy ? "…" : "ENTRAR"
                    onClicked: page.submit(false)
                }
            }
        }
    }

    // Signed in: which account, how fresh the copy is, and the two actions.
    Island {
        visible: page.sync.signedIn
        look: page.look
        Layout.fillWidth: true
        Layout.fillHeight: true
        padding: 8

        ColumnLayout {
            anchors.fill: parent
            spacing: 6

            Item {
                Layout.fillHeight: true
            }
            Kirigami.Icon {
                Layout.alignment: Qt.AlignHCenter
                implicitWidth: 32
                implicitHeight: 32
                source: page.sync.state === SyncClient.Failed ? "state-error-symbolic"
                      : page.busy ? "state-sync-symbolic" : "cloudstatus-symbolic"
                isMask: true
                color: page.sync.state === SyncClient.Failed ? page.look.negative : page.look.tint
            }
            PC.Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                text: page.sync.email
                elide: Text.ElideMiddle
                color: page.look.ink
                font.family: page.look.monoFamily
            }
            PC.Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                maximumLineCount: 3
                elide: Text.ElideRight
                textFormat: Text.PlainText
                font: Kirigami.Theme.smallFont
                color: page.sync.state === SyncClient.Failed ? page.look.negative : page.look.muted
                text: {
                    clockTick.tick;
                    if (page.sync.state === SyncClient.Failed || page.busy) {
                        return page.sync.message;
                    }
                    return page.since(page.sync.lastSync);
                }
            }
            PC.Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                text: "Tus tareas también están en la app de Android."
                font: Kirigami.Theme.smallFont
                color: page.look.muted
            }
            Item {
                Layout.fillHeight: true
            }
            RowLayout {
                Layout.fillWidth: true
                spacing: 4
                TextButton {
                    text: "SALIR"
                    enabled: true
                    onClicked: page.sync.signOut()
                }
                TextButton {
                    primary: true
                    text: "SINCRONIZAR"
                    onClicked: page.sync.syncNow()
                }
            }
        }
    }
}
