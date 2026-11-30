#pragma once

#include <QFileSystemWatcher>
#include <QObject>
#include <QtQml/qqmlregistration.h>

class DesktopAppearance : public QObject
{
    Q_OBJECT
    QML_ELEMENT
    QML_SINGLETON
    Q_PROPERTY(qreal surfaceOpacity READ surfaceOpacity NOTIFY surfaceOpacityChanged)

public:
    explicit DesktopAppearance(QObject *parent = nullptr);
    qreal surfaceOpacity() const;

Q_SIGNALS:
    void surfaceOpacityChanged();

private:
    void watchFiles();
    void reload();

    const QString m_configDir;
    QFileSystemWatcher m_watcher;
    qreal m_surfaceOpacity = 0.88;
};
