#include "desktopappearance.h"

#include <KConfig>
#include <KConfigGroup>
#include <QDir>
#include <QFileInfo>
#include <QStandardPaths>

using namespace Qt::StringLiterals;

DesktopAppearance::DesktopAppearance(QObject *parent)
    : QObject(parent)
    , m_configDir(QStandardPaths::writableLocation(QStandardPaths::GenericConfigLocation))
{
    if (QFileInfo(m_configDir).isDir()) {
        m_watcher.addPath(m_configDir);
    }
    connect(&m_watcher, &QFileSystemWatcher::fileChanged, this, [this] {
        // KConfig may replace a file atomically; reattach after a replacement.
        watchFiles();
        reload();
    });
    connect(&m_watcher, &QFileSystemWatcher::directoryChanged, this, [this] {
        const auto previousFiles = m_watcher.files();
        watchFiles();
        if (previousFiles != m_watcher.files()) {
            reload();
        }
    });
    watchFiles();
    reload();
}

qreal DesktopAppearance::surfaceOpacity() const
{
    return m_surfaceOpacity;
}

void DesktopAppearance::watchFiles()
{
    for (const QString &name : {u"kdeglobals"_s, u"darklyrc"_s}) {
        const QString path = QDir(m_configDir).filePath(name);
        if (!m_watcher.files().contains(path) && QFileInfo(path).isFile()) {
            m_watcher.addPath(path);
        }
    }
}

void DesktopAppearance::reload()
{
    const KConfig globals(u"kdeglobals"_s, KConfig::NoGlobals);
    const QString style = globals.group(u"KDE"_s).readEntry("widgetStyle", QString());
    qreal opacity = 0.88;
    if (style.compare(u"Darkly"_s, Qt::CaseInsensitive) == 0) {
        const KConfig darkly(u"darklyrc"_s, KConfig::NoGlobals);
        // Preserve enough contrast for a desktop card even over a bright image.
        opacity = qBound(65, darkly.group(u"Style"_s).readEntry("DolphinViewOpacity", 80), 100) / 100.0;
    }
    if (m_surfaceOpacity != opacity) {
        m_surfaceOpacity = opacity;
        Q_EMIT surfaceOpacityChanged();
    }
}
