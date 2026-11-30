.pragma library

// Plasma's Clock exposes a JavaScript instant. Use its *local* day, even
// when UTC has already crossed midnight (or has not crossed it yet).
function iso(date) {
    const year = String(date.getFullYear()).padStart(4, "0");
    const month = String(date.getMonth() + 1).padStart(2, "0");
    const day = String(date.getDate()).padStart(2, "0");
    return year + "-" + month + "-" + day;
}

function atNoon(isoDate) {
    const parts = isoDate.split("-");
    return new Date(Number(parts[0]), Number(parts[1]) - 1, Number(parts[2]), 12);
}
