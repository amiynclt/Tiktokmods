#!/usr/bin/env python3
from pathlib import Path
import os, shutil, xml.etree.ElementTree as ET

root=Path(os.environ["PROJECT_DIR"]); app=root/"app"
java=app/"src/main/java/io/hushlsp"; java.mkdir(parents=True,exist_ok=True)
for name in ("HushFeedSettingsEntry.java","HushFeedCatalogActivity.java","HushFeedRuntimeHooks.java","HushPhotoDownload.java","HushStoryDownload.java","HushRuntimeDex.java","HushDexKit.java","HushHookStatus.java","HushProfilePictureDownload.java"):
    shutil.copy2(Path("overlay")/name,java/name)

# Remove the stale generated upstream catalogue from the extracted project.
stale_catalog = java/"HushFeedCatalog.java"
if stale_catalog.exists():
    stale_catalog.unlink()

# Add DexKit and the compile-time libraries required by its Java API signatures.
gradle_file=app/"build.gradle.kts"
if not gradle_file.exists():
    raise SystemExit("Missing app/build.gradle.kts; cannot add DexKit safely")
gradle_text=gradle_file.read_text()
required_dependencies = (
    'implementation("org.luckypray:dexkit:2.3.0")',
    'implementation("com.google.flatbuffers:flatbuffers-java:23.5.26")',
    'implementation("org.jetbrains.kotlin:kotlin-stdlib:2.0.21")',
)
missing_dependencies = [dep for dep in required_dependencies if dep not in gradle_text]
if missing_dependencies:
    if "dependencies {" not in gradle_text:
        raise SystemExit("No dependencies block found in app/build.gradle.kts")
    insertion = "dependencies {\n" + "".join("    " + dep + "\n" for dep in missing_dependencies)
    gradle_text = gradle_text.replace("dependencies {", insertion, 1)
    gradle_file.write_text(gradle_text)

manifest=app/"src/main/AndroidManifest.xml"
ET.register_namespace("android","http://schemas.android.com/apk/res/android")
tree=ET.parse(manifest); manifest_root=tree.getroot()
# The original-photo worker performs HTTPS requests and checks active-network metering.
android_ns="{http://schemas.android.com/apk/res/android}"
for permission in ("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"):
    if not any(node.get(android_ns+"name")==permission for node in manifest_root.findall("uses-permission")):
        node=ET.Element("uses-permission")
        node.set(android_ns+"name",permission)
        manifest_root.insert(0,node)
application=manifest_root.find("application")
if application is None: raise SystemExit("Missing application element")
# Receive lifecycle reports emitted by the TikTok process and persist them for the status screen.
receiver_name=".HushHookStatus$HookStatusReceiver"
if not any(a.get(android_ns+"name")==receiver_name for a in application.findall("receiver")):
    receiver=ET.SubElement(application,"receiver")
    receiver.set(android_ns+"name",receiver_name)
    receiver.set(android_ns+"exported","true")
    filt=ET.SubElement(receiver,"intent-filter")
    action=ET.SubElement(filt,"action")
    action.set(android_ns+"name","io.hushlsp.ACTION_HOOK_STATUS")
name=".HushFeedCatalogActivity"
if not any(a.get("{http://schemas.android.com/apk/res/android}name")==name for a in application.findall("activity")):
    a=ET.SubElement(application,"activity")
    a.set("{http://schemas.android.com/apk/res/android}name",name)
    a.set("{http://schemas.android.com/apk/res/android}exported","true")
    a.set("{http://schemas.android.com/apk/res/android}label","HushLSP runtime controls")
tree.write(manifest,encoding="utf-8",xml_declaration=True)

for entry in (app/"src/main").rglob("xposed_init"):
    if entry.exists():
        lines=[line for line in entry.read_text().splitlines()
               if line.strip() != "io.hushlsp.VoiceCommentsHook"]
        entry.write_text("\n".join(lines)+("\n" if lines else ""))

for a in list(application.findall("activity")):
    if a.get("{http://schemas.android.com/apk/res/android}name")==".VoiceCommentsSettingsActivity":
        application.remove(a)
tree.write(manifest,encoding="utf-8",xml_declaration=True)

settings=java/"SettingsActivity.java"
if settings.exists():
    source=settings.read_text()
    start=source.find('        Button voiceComments = new Button(this);')
    if start >= 0:
        end=source.find('        page.addView(voiceComments, voiceParams);',start)
        if end < 0: raise SystemExit("Found partial voice-comments button; refusing unsafe cleanup")
        end=source.find("\n",end)
        source=source[:start]+source[end+1:]
        settings.write_text(source)

# Register the runtime hook as an LSPosed entry point.
for entry in (app/"src/main").rglob("xposed_init"):
    lines=entry.read_text().splitlines() if entry.exists() else []
    if "io.hushlsp.HushFeedRuntimeHooks" not in lines:
        lines.append("io.hushlsp.HushFeedRuntimeHooks")
    entry.write_text("\n".join(lines)+"\n")
# Replace the legacy 147-toggle settings screen with the real HushLSP runtime-controls screen.
# The old SettingsActivity was the launcher and continued to expose Catalog.java's generic
# feature catalogue even after the separate reference activity had been cleaned up.
settings_activity = java/"SettingsActivity.java"
settings_activity.write_text("""package io.hushlsp;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Launcher bridge: show only the curated runtime controls, never the legacy 147-item catalogue. */
public final class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivity(new Intent(this, HushFeedCatalogActivity.class));
        finish();
    }
}
""")

# Remove the old generated feature catalogue from the extracted app source as well.
for obsolete in ("Catalog.java",):
    candidate = java/obsolete
    if candidate.exists():
        candidate.unlink()

print("Applied HushLSP runtime-only settings UI; legacy 147-item catalogue disabled.")
