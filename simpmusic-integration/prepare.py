#!/usr/bin/env python3
"""Prepare pinned, patched native JusPlayer (Greeny-Goblins) + SimpMusic dual-engine build."""
import argparse
import io
import json
import re
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
from android_extras import prepare_android_extras
from jusplayer_adapter import JUSPLAYER_SUBMODULES, prepare_jusplayer
from pipepipe_tls_patch import add_exclusive_repository, prepare_patched_pipepipe

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent


def run(*args, cwd=None, capture=False):
    return subprocess.run(args, cwd=cwd, check=True, stdout=subprocess.PIPE if capture else None).stdout


def archive(repo, commit, destination):
    run('git', 'cat-file', '-e', commit + '^{commit}', cwd=repo)
    data = run('git', 'archive', commit, cwd=repo, capture=True)
    destination.mkdir(parents=True, exist_ok=True)
    with tarfile.open(fileobj=io.BytesIO(data)) as source:
        if sys.version_info >= (3, 12):
            source.extractall(destination, filter='data')
        else:
            source.extractall(destination)


def fetch_or_archive(scratch, name, lock_entry, checkout_override, target):
    checkout = checkout_override
    if checkout is None:
        checkout = scratch / (name + '-git')
        run('git', 'init', '--quiet', str(checkout))
        run('git', '-C', str(checkout), 'fetch', '--depth=1', lock_entry['url'], lock_entry['commit'])
    archive(checkout.resolve(), lock_entry['commit'], target)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--simpmusic-source', type=Path, help='Optional existing SimpMusic Git checkout')
    parser.add_argument('--core-source', type=Path, help='Optional existing SimpMusic core Git checkout')
    parser.add_argument('--jusplayer-source', type=Path, help='Optional existing Greeny-Goblins Git checkout (with initialized submodules)')
    parser.add_argument('--dependency-cache', type=Path, help='Optional Gradle modules-2/files-2.1 cache for pinned TLS patch inputs')
    parser.add_argument('--foss', action='store_true', help='Use upstream no-op Cast and Last.fm modules')
    parser.add_argument('--credentials', type=Path, help='Optional .properties file with LASTFM_API_KEY, LASTFM_SECRET or SENTRY_DSN')
    args = parser.parse_args()

    lock = json.loads((HERE / 'upstream.lock.json').read_text())
    output = ROOT / '.simpmusic-build'
    marker = output / '.glyphix-generated'
    if output.exists() and not marker.exists():
        raise SystemExit('Refusing to replace an unrecognised .simpmusic-build directory.')

    with tempfile.TemporaryDirectory(prefix='.simpmusic-prepare-', dir=ROOT) as scratch:
        scratch = Path(scratch)
        source = scratch / 'prepared'

        # 1. Fetch & patch SimpMusic + SimpMusic core
        for name, checkout, target in [
            ('simpmusic', args.simpmusic_source, source),
            ('core', args.core_source, source / 'core'),
        ]:
            fetch_or_archive(scratch, name, lock[name], checkout, target)

        for name, target in [('simpmusic', source), ('core', source / 'core')]:
            run('git', 'init', '--quiet', str(target))
            patch = HERE / 'patches' / (name + '.patch')
            run('git', 'apply', '--check', str(patch), cwd=target)
            run('git', 'apply', str(patch), cwd=target)
            if name == 'core':
                # Glyphix 3 advertises only the host-rendered classic Android Auto media surface.
                auto_patch = HERE / 'patches' / 'android-auto.patch'
                run('git', 'apply', '--check', str(auto_patch), cwd=target)
                run('git', 'apply', str(auto_patch), cwd=target)

        # 2. Fetch & adapt JusPlayer (Greeny-Goblins) + its 4 code submodules
        jp_root = source / 'jusplayer-upstream'
        jp_local = args.jusplayer_source.resolve() if args.jusplayer_source else None
        fetch_or_archive(scratch, 'jusplayer', lock['jusplayer'], jp_local, jp_root)
        for lock_key, sub_rel in [
            ('jusplayer_core', 'core'),
            ('jusplayer_lyrics', 'lyrics'),
            ('jusplayer_moriextractor', 'moriextractor'),
            ('jusplayer_morideobfuscator', 'morideobfuscator'),
        ]:
            sub_override = (jp_local / sub_rel) if (jp_local and (jp_local / sub_rel / '.git').exists()) else None
            fetch_or_archive(scratch, lock_key, lock[lock_key], sub_override, jp_root / sub_rel)

        jp_modules_count = prepare_jusplayer(jp_root, ROOT)
        print(f'Prepared JusPlayer (Greeny-Goblins): {jp_modules_count} Gradle library modules')

        # 3. Normalise API 37.0 CompileSdkSpec across all Gradle scripts
        for script in source.rglob('build.gradle.kts'):
            text = script.read_text()
            text = re.sub(
                r'(?m)^([ \t]*)compileSdk = 37[ \t]*$',
                r'\1compileSdk { version = release(37) { minorApiLevel = 0 } }',
                text,
            )
            script.write_text(text)

        # 4. Wire unified settings.gradle.kts: SimpMusic libraries + JusPlayer libraries + Glyphix host
        settings = add_exclusive_repository((source / 'settings.gradle.kts').read_text())
        for module in ['androidApp', 'vivoAndroidApp', 'desktopApp']:
            settings = settings.replace('    ":' + module + '",\n', '')

        jp_includes = ['\n// Embedded JusPlayer (Greeny-Goblins) primary music engine']
        jp_includes.append('include(":jusplayer")')
        jp_includes.append('project(":jusplayer").projectDir = file("jusplayer-upstream/app")')
        for mod_name, rel_path in JUSPLAYER_SUBMODULES:
            jp_includes.append(f'include(":{mod_name}")')
            jp_includes.append(f'project(":{mod_name}").projectDir = file("jusplayer-upstream/{rel_path}")')

        settings += '\n'.join(jp_includes) + '\n'
        settings += '\ninclude(":glyphix")\nproject(":glyphix").projectDir = file("../app")\nproject(":glyphix").buildFileName = "build-simpmusic.gradle"\n'
        (source / 'settings.gradle.kts').write_text(settings)

        # 5. Add Google Services + Hilt plugins to root build.gradle.kts, align KSP to 2.3.10
        build_text = (source / 'build.gradle.kts').read_text()
        build_text = build_text.replace(
            'plugins {',
            'plugins {\n    id("com.google.gms.google-services") version "4.4.4" apply false\n    id("com.google.dagger.hilt.android") version "2.60.1" apply false',
            1,
        )
        build_text += '\napply(from = "../simpmusic-integration/verify-pipepipe.gradle")\n'
        (source / 'build.gradle.kts').write_text(build_text)

        toml_path = source / 'gradle/libs.versions.toml'
        toml_text = toml_path.read_text()
        toml_text = toml_text.replace('ksp = "2.3.9"', 'ksp = "2.3.10"')
        toml_path.write_text(toml_text)

        # 6. Configure gradle.properties (enable sufficient heap for dual-engine build + KSP/Hilt)
        properties = (source / 'gradle.properties').read_text()
        properties = properties.replace('isFullBuild=true', 'isFullBuild=' + ('false' if args.foss else 'true'))
        properties = properties.replace('org.gradle.unsafe.configuration-cache=true', 'org.gradle.configuration-cache=false')
        if 'org.gradle.jvmargs=' in properties:
            properties = re.sub(r'(?m)^org\.gradle\.jvmargs=.*$', 'org.gradle.jvmargs=-Xmx6g -XX:MaxMetaspaceSize=2g -Dfile.encoding=UTF-8', properties)
        else:
            properties += '\norg.gradle.jvmargs=-Xmx6g -XX:MaxMetaspaceSize=2g -Dfile.encoding=UTF-8\n'
        properties += '\nksp.incremental=false\nandroid.nonTransitiveRClass=true\n'
        (source / 'gradle.properties').write_text(properties)

        # Use caller's JDK 21 instead of forcing upstream's Microsoft vendor.
        (source / 'gradle/gradle-daemon-jvm.properties').unlink(missing_ok=True)

        # Android SDK path only
        local = ROOT / 'local.properties'
        if local.exists():
            sdk = [line for line in local.read_text().splitlines() if line.startswith('sdk.dir=')]
            (source / 'local.properties').write_text('\n'.join(sdk) + '\n')
        if args.credentials:
            allowed = {'LASTFM_API_KEY', 'LASTFM_SECRET', 'SENTRY_DSN'}
            selected = [line for line in args.credentials.read_text().splitlines() if line.split('=', 1)[0].strip() in allowed]
            with (source / 'local.properties').open('a') as config:
                config.write('\n'.join(selected) + '\n')

        extras = prepare_android_extras(source, ROOT)
        print('Prepared SimpMusic Android extras:', extras[0], 'source files with resolved resources')
        prepare_patched_pipepipe(source, args.dependency_cache)
        (source / '.glyphix-generated').write_text(json.dumps(lock, indent=2) + '\n')
        if output.exists():
            shutil.rmtree(output)
        shutil.move(str(source), str(output))

    print('Prepared unified JusPlayer + SimpMusic native sources. Build with:')
    print('  bash .simpmusic-build/gradlew -p .simpmusic-build :glyphix:assembleDebug')


if __name__ == '__main__':
    main()
