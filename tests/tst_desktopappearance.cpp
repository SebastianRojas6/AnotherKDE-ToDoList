#include "desktopappearance.h"

#include <QSaveFile>
#include <QTemporaryDir>
#include <QTest>

using namespace Qt::StringLiterals;

class DesktopAppearanceTest : public QObject
{
    Q_OBJECT

private Q_SLOTS:
    void followsDarklyWithoutReloadingTheWidget();
};

void DesktopAppearanceTest::followsDarklyWithoutReloadingTheWidget()
{
    QTemporaryDir config;
    QVERIFY(config.isValid());
    qputenv("XDG_CONFIG_HOME", config.path().toUtf8());

    const auto write = [&config](const QString &name, const QByteArray &content) {
        QSaveFile file(config.filePath(name));
        return file.open(QIODevice::WriteOnly) && file.write(content) == content.size() && file.commit();
    };
    const QString globals = u"kdeglobals"_s;
    const QString darkly = u"darklyrc"_s;
    QVERIFY(write(globals, "[KDE]\nwidgetStyle=Darkly\n"));
    QVERIFY(write(darkly, "[Style]\nDolphinViewOpacity=80\n"));
    DesktopAppearance appearance;
    QCOMPARE(appearance.surfaceOpacity(), 0.8);

    QVERIFY(write(darkly, "[Style]\nDolphinViewOpacity=100\n"));
    QTRY_COMPARE(appearance.surfaceOpacity(), 1.0);
    QVERIFY(write(darkly, "[Style]\nDolphinViewOpacity=20\n"));
    QTRY_COMPARE(appearance.surfaceOpacity(), 0.65);
    QVERIFY(write(globals, "[KDE]\nwidgetStyle=Breeze\n"));
    QTRY_COMPARE(appearance.surfaceOpacity(), 0.88);
}

QTEST_GUILESS_MAIN(DesktopAppearanceTest)
#include "tst_desktopappearance.moc"
