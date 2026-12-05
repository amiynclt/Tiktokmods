#!/usr/bin/env python3
from pathlib import Path
import shutil
import xml.etree.ElementTree as ET
import os

root = Path(os.environ["PROJECT_DIR"])
app = root / "app"
java_dir = app / "src/main/java/io/hushlsp"
java_dir.mkdir(parents=True, exist_ok=True)
for name in ("HushFeedCatalog.java", "HushFeedCatalogActivity.java"):
    shutil.copy2(Path("overlay") / name, java_dir / name)

# Add the catalog Activity to the existing module manifest.
manifest = app / "src/main/AndroidManifest.xml"
ET.register_namespace("android", "http://schemas.android.com/apk/res/android")
tree = ET.parse(manifest)
mroot = tree.getroot()
application = mroot.find("application")
if application is None:
    raise SystemExit("AndroidManifest.xml has no application element")
activity_name = ".HushFeedCatalogActivity"
if not any(a.get("{http://schemas.android.com/apk/res/android}name") == activity_name for a in application.findall("activity")):
    activity = ET.SubElement(application, "activity")
    activity.set("{http://schemas.android.com/apk/res/android}name", activity_name)
    activity.set("{http://schemas.android.com/apk/res/android}exported", "false")
    activity.set("{http://schemas.android.com/apk/res/android}label", "HushFeed feature library")
tree.write(manifest, encoding="utf-8", xml_declaration=True)

# Add a real entry point from the existing settings screen.
settings = java_dir / "SettingsActivity.java"
source = settings.read_text()
anchor = 'page.addView(search, new LinearLayout.LayoutParams(-1,dp(52)));'
button = '''
        Button hfLibrary = new Button(this);
        hfLibrary.setText("Browse HushFeed feature library");
        hfLibrary.setAllCaps(false);
        hfLibrary.setOnClickListener(v -> startActivity(new android.content.Intent(this, HushFeedCatalogActivity.class)));
        LinearLayout.LayoutParams hfParams = new LinearLayout.LayoutParams(-1, dp(48));
        hfParams.topMargin = dp(8);
        page.addView(hfLibrary, hfParams);
'''
if "Browse HushFeed feature library" not in source:
    if anchor not in source:
        raise SystemExit("SettingsActivity insertion point not found; refusing a blind edit")
    source = source.replace(anchor, anchor + button, 1)
    settings.write_text(source)
print("Applied HushFeed catalog UI overlay")
