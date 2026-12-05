#!/usr/bin/env python3
from pathlib import Path
import os, shutil, xml.etree.ElementTree as ET

root=Path(os.environ["PROJECT_DIR"]); app=root/"app"
java=app/"src/main/java/io/hushlsp"; java.mkdir(parents=True,exist_ok=True)
for name in ("HushFeedCatalog.java","HushFeedCatalogActivity.java","VoiceCommentsHook.java","VoiceCommentsSettingsActivity.java"):
    shutil.copy2(Path("overlay")/name,java/name)

# Include dexlib2 to inspect the target APK's bytecode by the stable AB key.
gradle=app/"build.gradle.kts"
if not gradle.exists(): gradle=app/"build.gradle"
g=gradle.read_text()
dep='implementation("com.android.tools.smali:smali-dexlib2:3.0.10")'
if "smali-dexlib2" not in g:
    pos=g.find("dependencies")
    if pos<0: raise SystemExit("No dependencies block found")
    brace=g.find("{",pos)
    if brace<0: raise SystemExit("Malformed dependencies block")
    g=g[:brace+1]+"\n    "+dep+"\n    "+g[brace+1:].lstrip()
    gradle.write_text(g)

# Register the second legacy Xposed entrypoint alongside the existing MainHook.
entries=list((app/"src/main").rglob("xposed_init"))
if not entries:
    raise SystemExit("No legacy assets/xposed_init found; refusing to produce an inactive hook")
for entry in entries:
    old=entry.read_text() if entry.exists() else ""
    line="io.hushlsp.VoiceCommentsHook"
    if line not in old:
        entry.parent.mkdir(parents=True,exist_ok=True)
        entry.write_text(old.rstrip()+"\n"+line+"\n")

# Register both activities in the app manifest.
manifest=app/"src/main/AndroidManifest.xml"
ET.register_namespace("android","http://schemas.android.com/apk/res/android")
tree=ET.parse(manifest); application=tree.getroot().find("application")
if application is None: raise SystemExit("Missing application element")
for name,label in [(".HushFeedCatalogActivity","HushFeed feature library"),(".VoiceCommentsSettingsActivity","Voice comments")]:
    if not any(a.get("{http://schemas.android.com/apk/res/android}name")==name for a in application.findall("activity")):
        a=ET.SubElement(application,"activity")
        a.set("{http://schemas.android.com/apk/res/android}name",name)
        a.set("{http://schemas.android.com/apk/res/android}exported","false")
        a.set("{http://schemas.android.com/apk/res/android}label",label)
tree.write(manifest,encoding="utf-8",xml_declaration=True)

# Add the voice-comment setting to the existing settings screen.
settings=java/"SettingsActivity.java"; source=settings.read_text()
anchor='page.addView(search, new LinearLayout.LayoutParams(-1,dp(52)));'
button='''
        Button voiceComments = new Button(this);
        voiceComments.setText("Voice comments");
        voiceComments.setAllCaps(false);
        voiceComments.setOnClickListener(v -> startActivity(new android.content.Intent(this, VoiceCommentsSettingsActivity.class)));
        LinearLayout.LayoutParams voiceParams = new LinearLayout.LayoutParams(-1, dp(48));
        voiceParams.topMargin = dp(8);
        page.addView(voiceComments, voiceParams);
'''
if "VoiceCommentsSettingsActivity.class" not in source:
    if anchor not in source: raise SystemExit("SettingsActivity insertion point not found; refusing a blind edit")
    source=source.replace(anchor,anchor+button,1); settings.write_text(source)
print("Applied voice-comment runtime resolver, settings, dependency, and entrypoint")
