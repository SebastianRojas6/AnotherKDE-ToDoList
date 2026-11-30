import QtQuick
import QtTest
import "../qml/dates.js" as Dates

TestCase {
    name: "LocalDates"

    function test_localMidnight(): void {
        for (const minutes of [0, 1, 12 * 60, 23 * 60 + 59]) {
            const date = new Date(2026, 10, 29, 0, minutes);
            compare(Dates.iso(date), "2026-11-29");
        }
        const midnight = new Date(2026, 10, 29, 24, 0);
        compare(Dates.iso(midnight), "2026-11-30");
    }

    function test_calendarRoundTrip(): void {
        for (const iso of ["2026-01-01", "2026-11-29", "2028-02-29", "2028-12-31"]) {
            compare(Dates.iso(Dates.atNoon(iso)), iso);
        }
    }
}
