"""Regression checks against prepared integration source; no account or backup data opened."""
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
PREPARED = ROOT / ".simpmusic-build"
NAMESPACE = "{http://schemas.android.com/apk/res/android}"
DOMAINS = {"root", "file", "database", "sharedpref", "external",
           "device_root", "device_file", "device_database", "device_sharedpref"}

for relative in ("app/src/main/AndroidManifest.xml", "simpmusic-integration/src/main/AndroidManifest.xml"):
    app = ET.parse(ROOT / relative).getroot().find("application")
    assert app.get(NAMESPACE + "allowBackup") == "false"
    assert app.get(NAMESPACE + "fullBackupContent") == "@xml/glyphix_backup_rules"
    assert app.get(NAMESPACE + "dataExtractionRules") == "@xml/glyphix_data_extraction_rules"
backup = ET.parse(ROOT / "app/src/main/res/xml/glyphix_backup_rules.xml").getroot()
extraction = ET.parse(ROOT / "app/src/main/res/xml/glyphix_data_extraction_rules.xml").getroot()
for rules in (backup, extraction.find("cloud-backup"), extraction.find("device-transfer")):
    assert {node.get("domain") for node in rules.findall("exclude") if node.get("path") == "."} == DOMAINS

extras = PREPARED / "glyphix-android-extras/src"
worker = (extras / "AutoBackupWorker.kt").read_text()
assert "override suspend fun doWork(): Result = Result.success()" in worker
assert "FileOutputStream" not in worker and "createBackupFile" not in worker
scheduler = (extras / "AutoBackupScheduler.kt").read_text()
assert "cancelUniqueWork(WORK_NAME)" in scheduler and "cancelAllWorkByTag(WORK_TAG)" in scheduler
assert "setAutoBackupEnabled(false)" in scheduler and "enqueueUniquePeriodicWork" not in scheduler

simp = (PREPARED / "composeApp/src/androidMain/kotlin/com/maxrave/simpmusic/viewModel/SettingsViewModel.android.kt").read_text()
restore = simp.split("actual suspend fun restoreNative(", 1)[1].split("private fun backupFolder(", 1)[0]
export = simp.split("actual suspend fun backupNative(", 1)[1].split("actual fun getPackageName()", 1)[0]
assert "throw IllegalStateException" in restore and "openInputStream" not in restore
assert "throw IllegalStateException" in export and "openOutputStream" not in export
screen = (PREPARED / "composeApp/src/commonMain/kotlin/com/maxrave/simpmusic/ui/screen/home/SettingScreen.kt").read_text()
group = screen.split('item(key = "backup")', 1)[1].split('item(key = "about_us")', 1)[0]
assert "backupLauncher.launch()" not in group and "restoreLauncher.launch()" not in group
assert "importLauncher.launch()" in group

jus = PREPARED / "jusplayer-upstream/app/src/main/kotlin/moe/rukamori/archivetune"
vm = (jus / "viewmodels/BackupRestoreViewModel.kt").read_text()
backup_fn = vm.split("        fun backup(", 1)[1].split("        fun restore(", 1)[0]
restore_fn = vm.split("        fun restore(", 1)[1].split("        private suspend fun writeSettingsToXml(", 1)[0]
validate_fn = vm.split("        suspend fun validateBackup(", 1)[1].split("        companion object {", 1)[0]
for func in (backup_fn, restore_fn, validate_fn):
    assert "Full music backup and restore are disabled" in func
    assert "openInputStream" not in func and "openOutputStream" not in func
assert "fun importPlaylistFromCsv" in vm
ui = (jus / "ui/screens/settings/BackupAndRestore.kt").read_text()
assert "onClick = { showBackupOptionsDialog = true }" not in ui
assert 'onClick = { restoreLauncher.launch(arrayOf("application/octet-stream", "application/zip")) }' not in ui
assert "importM3uLauncherOnline.launch" in ui

print("Backup policy: both manifests, all Android transfer domains, scheduled worker, manual routes and playlist imports verified")
