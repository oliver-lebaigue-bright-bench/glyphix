# SPDX-License-Identifier: GPL-3.0-only
"""Adapt pinned Android-only music widgets and backup workers to the Glyphix host."""
from pathlib import Path
import copy
import re
import shutil
import xml.etree.ElementTree as ET


def prepare_android_extras(source: Path, host: Path):
    upstream = source / 'androidApp/src/main'
    output = source / 'glyphix-android-extras'
    java = output / 'src'
    resources = output / 'res'
    java.mkdir(parents=True)
    resources.mkdir(parents=True)
    refs = {('xml', name) for name in ('turntable_widget_info', 'playlists_widget_info', 'insights_widget_info')}
    refs.update({('string', 'widget_' + name + '_label') for name in ('turntable', 'playlists', 'insights')})
    for folder in ('ui/widget', 'service/backup'):
        for original in (upstream / 'java/com/maxrave/simpmusic' / folder).glob('*.kt'):
            text = original.read_text()
            text = text.replace('import com.maxrave.simpmusic.MainActivity', 'import com.glyphix.app.ui.MainActivity')
            text = text.replace('import com.maxrave.simpmusic.R\n', 'import com.glyphix.app.R\n')
            text = text.replace('R.drawable.holder', 'R.mipmap.ic_launcher')
            if 'actionStartActivity<MainActivity>()' in text:
                if 'import android.content.Intent\n' not in text:
                    text = text.replace('import android.content.Context\n', 'import android.content.Context\nimport android.content.Intent\n')
                text = text.replace('import androidx.glance.action.actionStartActivity', 'import androidx.glance.appwidget.action.actionStartActivity')
                text = text.replace('actionStartActivity<MainActivity>()',
                    'actionStartActivity(Intent(context, MainActivity::class.java).setAction("androidx.car.app.media.action.SHOW_MEDIA_PLAYBACK"))')
            # Keep Glyphix backup retention separate from another installed SimpMusic app.
            text = text.replace('simpmusic_backup_', 'glyphix_music_backup_')
            text = text.replace('Download/SimpMusic', 'Download/Glyphix/Music')
            text = text.replace('Downloads/SimpMusic', 'Downloads/Glyphix/Music')
            if original.name == 'AutoBackupWorker.kt':
                # An already-enqueued worker must not export raw credential-bearing stores after an upgrade.
                text = """package com.maxrave.simpmusic.service.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = Result.success()
}
"""
            elif original.name == 'AutoBackupScheduler.kt':
                # Cancel existing work; never delete existing user backup files.
                text = """package com.maxrave.simpmusic.service.backup

import android.content.Context
import androidx.work.WorkManager
import com.maxrave.domain.manager.DataStoreManager

class AutoBackupScheduler(
    private val context: Context,
    private val dataStoreManager: DataStoreManager,
) {
    suspend fun observeAndSchedule() {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(WORK_NAME)
        workManager.cancelAllWorkByTag(WORK_TAG)
        dataStoreManager.setAutoBackupEnabled(false)
    }
    companion object {
        const val WORK_NAME = "AutoBackupWorker"
        const val WORK_TAG = "auto_backup"
    }
}
"""
            (java / original.name).write_text('// Adapted from pinned SimpMusic Android source; see upstream.lock.json and GPL notices.\n' + text)
            refs.update(re.findall(r'(?<![\w.])R\.([a-z_]+)\.([A-Za-z0-9_]+)', text))

    disable_raw_simp_backups(source)

    upstream_res = upstream / 'res'
    host_res = host / 'app/src/main/res'
    def value_index(root):
        entries = {}
        for file in (root / 'values').glob('*.xml'):
            for node in ET.parse(file).getroot():
                name = node.get('name')
                if name:
                    kind = {'string-array': 'array', 'integer-array': 'array'}.get(node.tag, node.tag)
                    if node.tag == 'item': kind = node.get('type', kind)
                    entries[(kind, name)] = node
        return entries
    values = value_index(upstream_res)
    host_values = value_index(host_res)
    bundled_values = ET.Element('resources')
    done = set()
    pattern = re.compile(r'@([a-z_]+)/([A-Za-z0-9_]+)')
    def files_for(root, kind, name):
        return [file for directory in root.glob(kind + '*') if directory.is_dir()
                for file in directory.glob(name + '.*') if file.is_file()]
    def resolve(kind, name):
        key = (kind, name)
        if key in done or kind in ('android', 'id'): return
        done.add(key)
        if key in host_values or files_for(host_res, kind, name): return
        if key in values:
            node = copy.deepcopy(values[key])
            if kind == 'string' and name.endswith('_label'):
                node.text = 'Glyphix Music · ' + (node.text or '')
            bundled_values.append(node)
            for ref in pattern.findall(ET.tostring(node, encoding='unicode')): resolve(*ref)
            return
        files = files_for(upstream_res, kind, name)
        if not files: raise ValueError('Unresolved music widget resource: ' + kind + '/' + name)
        for file in files:
            target = resources / file.relative_to(upstream_res)
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(file, target)
            if file.suffix == '.xml':
                text = file.read_text()
                if file.name == 'widget_preview_playlists.xml':
                    # Launcher RemoteViews require framework ImageViews and android:tint.
                    text = text.replace('<LinearLayout xmlns:android=', '<LinearLayout xmlns:tools="http://schemas.android.com/tools" tools:ignore="UseAppTint" xmlns:android=', 1)
                    target.write_text(text)
                for ref in pattern.findall(text): resolve(*ref)
    for key in sorted(refs): resolve(*key)
    target = resources / 'values/glyphix_music_widgets.xml'
    target.parent.mkdir(parents=True, exist_ok=True)
    ET.indent(bundled_values)
    ET.ElementTree(bundled_values).write(target, encoding='unicode', xml_declaration=True)
    return len(list(java.glob('*.kt'))), len(done)


def disable_raw_simp_backups(source: Path):
    """Disable full database/DataStore export/import in this integrated app only."""
    message = "Full music backup and restore are disabled until credential-safe backups are available."
    native = source / 'composeApp/src/androidMain/kotlin/com/maxrave/simpmusic/viewModel/SettingsViewModel.android.kt'
    text = native.read_text()
    for function, next_marker in (
        ('actual suspend fun restoreNative(', 'private fun backupFolder('),
        ('actual suspend fun backupNative(', 'actual fun getPackageName()'),
    ):
        start = text.index(function)
        signature_end = text.index(') {', start) + len(') {')
        end = text.index(next_marker, signature_end)
        text = text[:signature_end] + '\n    throw IllegalStateException("' + message + '")\n}\n\n' + text[end:]
    native.write_text(text)

    # Keep ordinary playlist imports available, but remove raw backup/restore and auto-export controls.
    screen = source / 'composeApp/src/commonMain/kotlin/com/maxrave/simpmusic/ui/screen/home/SettingScreen.kt'
    text = screen.read_text()
    start = text.index('        item(key = "backup") {')
    end = text.index('        item(key = "about_us") {', start)
    old = text[start:end]
    assert 'backupLauncher.launch()' in old and 'restoreLauncher.launch()' in old and 'importLauncher.launch()' in old
    text = text[:start] + """        item(key = "backup") {
            SettingGroup(title = stringResource(Res.string.backup)) {
                Text(
                    "Full music backup and restore are disabled until credential-safe backups are available. Existing backup files are unchanged.",
                    style = typo().bodySmall,
                )
                SettingItem(
                    title = stringResource(Res.string.import_data),
                    subtitle = stringResource(Res.string.import_playlists_from_other_apps),
                    onClick = {
                        coroutineScope.launch { importLauncher.launch() }
                    },
                )
            }
        }
""" + text[end:]
    screen.write_text(text)
