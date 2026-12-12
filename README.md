<div align="center">

# AnotherKDE-ToDoList

A daily to-do widget for KDE Plasma.

[![KDE Plasma 6.8+](https://img.shields.io/badge/KDE_Plasma-6.8+-1D99F3?style=for-the-badge&logo=kdeplasma&logoColor=white)](https://kde.org/plasma-desktop/)
[![Qt 6.9+](https://img.shields.io/badge/Qt-6.9+-41CD52?style=for-the-badge&logo=qt&logoColor=white)](https://doc.qt.io/qt-6/qmlapplications.html)
[![SQLite](https://img.shields.io/badge/SQLite-003B57?style=for-the-badge&logo=sqlite&logoColor=white)](https://sqlite.org/)
[![Fedora 44](https://img.shields.io/badge/Fedora_44-tested-51A2DA?style=for-the-badge&logo=fedora&logoColor=white)](https://fedoraproject.org/kde/)
[![GPL v3](https://img.shields.io/github/license/SebastianRojas6/AnotherKDE-ToDoList?style=for-the-badge)](LICENSE)

| Today's tasks | Daily history |
| :---: | :---: |
| ![Hoy showing two tasks and one completed checkbox](assets/tasks.png) | ![Hoy showing the daily history and the Export Markdown button](assets/history.png) |

</div>

## Features

- Unfinished tasks carry over to the next day at local midnight.
- Double-click a task (or press **F2**) to rename it in place.
- A week strip marks each past day: green when everything was done, hollow when something stayed open. Past days can be exported to Markdown.
- Floating islands drawn like a Panel Colorizer taskbar: 50 % black over a blurred copy of the wallpaper, with the same border and shadow. Icons take the highlight hue, progress uses the positive color, and titles use Adwaita Mono when it is installed.
- Follows KDE colors. With no wallpaper to blur, such as in a panel, the islands take Dolphin's opacity when Darkly is active.

## Installation

Requires KDE Plasma 6.8+ and Qt 6.9+. Darkly is optional.

```bash
sudo dnf install git gcc-c++ make cmake extra-cmake-modules plasma-workspace libplasma-devel \
    qt6-qtbase-devel qt6-qtdeclarative-devel kf6-kcoreaddons-devel kf6-kconfig-devel

git clone https://github.com/SebastianRojas6/AnotherKDE-ToDoList.git
cd AnotherKDE-ToDoList
cmake -S . -B build -DCMAKE_INSTALL_PREFIX=/usr -DCMAKE_BUILD_TYPE=Release -DBUILD_TESTING=OFF
cmake --build build --parallel
sudo cmake --install build
```

## Phone sync

Tasks can also be viewed and edited from an Android app (`android/`), through a free Supabase project that both share.

1. Prepare the project as described in [supabase/README.md](supabase/README.md).
2. In the widget, press the cloud button, enter the project URL, the anon key, and an email and password. **Create account** registers the email; **Sign in** uses it.
3. Build the app with Android Studio, or from the command line, after adding the project to `android/local.properties`:

   ```properties
   supabase.url=https://<project>.supabase.co
   supabase.key=<anon key>
   ```

   ```bash
   cd android && ./gradlew installDebug
   ```

4. Sign in with the same account on the phone.

Each side keeps its own history and keeps working offline. Changes sync about a minute later on the desktop, within 15 seconds while the app is open on the phone, and every 15 minutes in the background.

## Usage

Add **AnotherKDE-ToDoList** from Plasma's widget picker. Press **Enter** to add a task and click its circle to finish it. Open the history to browse past days by week or month, or export one as Markdown.

---

[Report a bug](https://github.com/SebastianRojas6/AnotherKDE-ToDoList/issues/new?labels=bug) · [Request a feature](https://github.com/SebastianRojas6/AnotherKDE-ToDoList/issues/new?labels=enhancement) · Licensed under [GPL v3](LICENSE)
