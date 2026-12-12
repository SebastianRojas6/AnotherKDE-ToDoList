cmake_minimum_required(VERSION 3.22)
project(plasma-hoy VERSION 1.0.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(ECM 6 REQUIRED NO_MODULE)
set(CMAKE_MODULE_PATH ${ECM_MODULE_PATH})
include(KDEInstallDirs)
include(KDECMakeSettings)
include(KDECompilerSettings NO_POLICY_SCOPE)
include(CTest)

find_package(Qt6 6.9 REQUIRED COMPONENTS Core Network Qml Quick Sql)
find_package(KF6Config REQUIRED)
find_package(KF6CoreAddons REQUIRED)
find_package(Plasma 6.8 REQUIRED)

set(applet_id local.sebastianrojas.hoy)
plasma_add_applet(${applet_id} GENERATE_APPLET_CLASS
    QML_SOURCES
        qml/main.qml
        qml/PanelStyle.qml
        qml/Island.qml
        qml/IconButton.qml
        qml/TaskCheck.qml
        qml/ProgressMeter.qml
        qml/DayDot.qml
        qml/WeekStrip.qml
        qml/TaskList.qml
        qml/TodayView.qml
        qml/HistoryView.qml
        qml/SyncView.qml
        qml/dates.js
    CPP_SOURCES
        src/desktopappearance.cpp src/desktopappearance.h
        src/taskstore.cpp src/taskstore.h
        src/syncclient.cpp src/syncclient.h
)
target_include_directories(${applet_id} PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} src)
target_link_libraries(${applet_id} PRIVATE Qt6::Network Qt6::Quick Qt6::Sql KF6::ConfigCore)

if(BUILD_TESTING)
    find_package(Qt6 REQUIRED COMPONENTS Test)
    add_executable(tst_taskstore tests/tst_taskstore.cpp src/taskstore.cpp src/taskstore.h)
    target_include_directories(tst_taskstore PRIVATE src)
    target_link_libraries(tst_taskstore PRIVATE Qt6::Qml Qt6::Sql Qt6::Test)
    add_test(NAME taskstore COMMAND tst_taskstore)
    add_executable(tst_desktopappearance tests/tst_desktopappearance.cpp src/desktopappearance.cpp src/desktopappearance.h)
    target_include_directories(tst_desktopappearance PRIVATE src)
    target_link_libraries(tst_desktopappearance PRIVATE Qt6::Qml Qt6::Test KF6::ConfigCore)
    add_test(NAME desktopappearance COMMAND tst_desktopappearance)
    foreach(zone IN ITEMS America/Lima Asia/Tokyo)
        add_test(NAME dates_${zone} COMMAND Qt6::qmltestrunner -input ${CMAKE_CURRENT_SOURCE_DIR}/tests/tst_dates.qml)
        set_tests_properties(dates_${zone} PROPERTIES ENVIRONMENT "TZ=${zone};QT_QPA_PLATFORM=offscreen;QT_QUICK_BACKEND=software")
    endforeach()
endif()
