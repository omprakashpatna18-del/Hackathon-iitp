"""Discovers installed Android apps and maps categories (including multi-app comparison)."""

from src.mobile.deep_links import list_installed_packages

KNOWN_CATEGORY_APPS: dict[str, list[tuple[str, str]]] = {
    "messaging": [
        ("com.whatsapp", "WhatsApp"),
        ("org.telegram.messenger", "Telegram"),
        ("com.google.android.apps.messaging", "Messages"),
    ],
    "ride": [
        ("com.ubercab", "Uber"),
        ("com.olacabs.customer", "Ola"),
        ("com.rapido.passenger", "Rapido"),
    ],
    "food": [
        ("com.application.zomato", "Zomato"),
        ("in.swiggy.android", "Swiggy"),
    ],
    "shopping": [
        ("in.amazon.mShop.android.shopping", "Amazon"),
        ("com.flipkart.android", "Flipkart"),
        ("com.grofers.customerapp", "Blinkit"),
        ("com.zeptoconsumerapp", "Zepto"),
        ("com.myntra.android", "Myntra"),
    ],
    "music": [
        ("com.spotify.music", "Spotify"),
        ("com.google.android.apps.youtube.music", "YouTube Music"),
        ("com.google.android.youtube", "YouTube"),
    ],
    "maps": [
        ("com.google.android.apps.maps", "Google Maps"),
    ],
    "payments": [
        ("com.google.android.apps.nbu.paisa.user", "Google Pay"),
        ("com.phonepe.app", "PhonePe"),
        ("net.one97.paytm", "Paytm"),
    ],
    "browser": [
        ("com.android.chrome", "Chrome"),
        ("com.sec.android.app.sbrowser", "Samsung Internet"),
    ],
    "notes": [
        ("com.samsung.android.app.notes", "Samsung Notes"),
        ("com.google.android.keep", "Google Keep"),
        ("com.microsoft.office.onenote", "OneNote"),
        ("notion.id", "Notion"),
    ],
    "calendar": [
        ("com.google.android.calendar", "Google Calendar"),
        ("com.samsung.android.calendar", "Samsung Calendar"),
    ],
    "email": [
        ("com.google.android.gm", "Gmail"),
        ("com.microsoft.office.outlook", "Outlook"),
    ],
    "clock": [
        ("com.sec.android.app.clockpackage", "Clock"),
        ("com.google.android.deskclock", "Clock"),
    ],
    "settings": [
        ("com.android.settings", "Settings"),
    ],
}


class AppRegistry:
    """Caches all installed apps per category on the user's phone."""

    def __init__(self, device_serial: str | None = None) -> None:
        self.device_serial = device_serial
        self.installed_packages: set[str] = set()
        self.category_apps: dict[str, list[tuple[str, str]]] = {}
        self.category_defaults: dict[str, tuple[str, str]] = {}

    def update_from_packages(self, packages: list[str]) -> dict[str, tuple[str, str]]:
        """Populate category maps directly from a list sent by the Android app (Zero-ADB)."""
        self.installed_packages = set(packages)
        self.category_apps.clear()
        self.category_defaults.clear()

        for category, candidates in KNOWN_CATEGORY_APPS.items():
            found = [(pkg, label) for pkg, label in candidates if pkg in self.installed_packages]
            if found:
                self.category_apps[category] = found
                self.category_defaults[category] = found[0]

        return self.category_defaults

    async def refresh(self) -> dict[str, tuple[str, str]]:
        """Query the phone via ADB and map available categories to installed apps."""
        packages = await list_installed_packages(serial=self.device_serial, third_party_only=False)
        return self.update_from_packages(packages)

    def summary_for_prompt(self) -> str:
        """Compact string listing all installed apps by category for the LLM compiler."""
        if not self.category_apps:
            return "No category apps cached yet; infer standard Android apps (Settings, Phone, Clock, Maps, Chrome)."
        lines = []
        for cat, apps in self.category_apps.items():
            app_str = ", ".join(f"{label} ({pkg})" for pkg, label in apps)
            lines.append(f"- {cat}: {app_str}")
        if self.installed_packages:
            known = {pkg for apps in self.category_apps.values() for pkg, _ in apps}
            others = sorted(p for p in self.installed_packages if p not in known)[:40]
            if others:
                lines.append(f"- other_installed_packages: {', '.join(others)}")
        lines.append("NOTE: Do NOT claim an app is missing unless you actually checked the Home screen / app drawer.")
        return "\n".join(lines)
