#!/usr/bin/env python3
"""核对真实构建及同源文档，整理六项 GitHub Release 附件和源码证据。"""

import argparse
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET
import zipfile


ROOT = pathlib.Path(__file__).resolve().parents[1]
VERSION = r'(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)'


def require_file(path):
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f'缺少或为空的发布文件：{path}')
    return path


def digest(data):
    return hashlib.sha256(data).hexdigest()


def normalized_source(data):
    return data.replace(b'\r\n', b'\n').replace(b'\r', b'\n')


def read_match(pattern, path):
    match = re.search(pattern, require_file(path).read_text(encoding='utf-8-sig'))
    if match is None:
        raise ValueError(f'无法读取构建版本：{path}')
    return match.group(1)


def read_versions(root=ROOT):
    """分别读取 App 与 JAR 源码版本，不接受临时 Gradle 属性覆盖发布版本。"""
    app = root / 'app/build.gradle'
    return {
        'appVersion': read_match(r"def appVersionName = providers\.gradleProperty\('appVersionName'\)\.getOrElse\('(" + VERSION + r")'\)", app),
        'versionCode': int(read_match(r'\bversionCode\s+([1-9][0-9]*)\b', app)),
        'clientVersion': read_match(r"def clientVersion = '(" + VERSION + r")'", root / 'huoyanSampleClient/build.gradle'),
    }


def check_tag(tag, app_version):
    if not re.fullmatch('v' + VERSION, tag) or tag != 'v' + app_version:
        raise ValueError('发布 tag 必须为 vMAJOR.MINOR.PATCH，并与 App 源码默认版本完全一致')


def expected_assets(versions):
    client = f"huoyan-sample-client-{versions['clientVersion']}"
    return {
        f"huoyan-sample-{versions['appVersion']}-release.apk", f'{client}.zip', f'{client}.jar',
        f'{client}-integration-guide.zh-CN.docx', f'{client}-integration-guide.en.docx', 'SHA256SUMS',
    }


def validate_zip(archive):
    """拒绝损坏、重复条目和越界路径，避免同名文件掩盖校验结果。"""
    names = archive.namelist()
    if len(names) != len(set(names)) or archive.testzip() is not None:
        raise ValueError(f'压缩包损坏或有重复条目：{archive.filename}')
    for entry in archive.infolist():
        # Windows ZipInfo 会规范化文件名；同时检查原始名称才能拒绝伪装的反斜线路径。
        name = entry.orig_filename
        path = pathlib.PurePosixPath(name)
        if '\\' in name or path.is_absolute() or '..' in path.parts:
            raise ValueError(f'压缩包路径无效：{name}')
    return {entry.filename for entry in archive.infolist() if not entry.is_dir()}


def verify_jar(path, client_version):
    with zipfile.ZipFile(require_file(path)) as archive:
        entries = validate_zip(archive)
        required = {
            'META-INF/MANIFEST.MF', 'META-INF/proguard/consumer-rules.pro', 'raw/config',
            'cc/huoyan/sdk/client/HuoyanSdkClient.class',
            'cc/huoyan/sample/sdk/client/HuoyanSampleClient.class',
            'cc/huoyan/app/aidl/ISdkCommService.class',
            'cc/huoyan/sample/sdk/client/internal/aidl/face/IFaceService.class',
        }
        if not required <= entries:
            raise ValueError(f'客户端 JAR 缺少入口、AIDL 或配置：{sorted(required - entries)}')
        manifest = archive.read('META-INF/MANIFEST.MF').decode('utf-8').replace('\r', '')
        if f'Implementation-Version: {client_version}\n' not in manifest:
            raise ValueError('客户端 JAR 版本与模块源码不一致')
        for name in entries:
            if name.startswith(('cc/huoyan/receipt/', 'cc/huoyan/sample/ui/', 'cc/huoyan/sample/data/')):
                raise ValueError(f'客户端 JAR 混入旧客户端或宿主业务类：{name}')
            if name.endswith('.class'):
                header = archive.read(name)[:8]
                if header[:4] != b'\xca\xfe\xba\xbe' or int.from_bytes(header[6:8], 'big') > 55:
                    raise ValueError(f'客户端包含超出 Java 11 的类：{name}')


def verify_word(path, language, versions, root=ROOT):
    """校验完整 Word 与生成源摘要；发布和 ZIP 直接复制这一份源码文档。"""
    source_path = 'huoyanSampleClient/INTEGRATION_GUIDE' + ('.en.md' if language == 'en' else '.md')
    source = normalized_source(require_file(root / source_path).read_bytes())
    with zipfile.ZipFile(require_file(path)) as document:
        entries = validate_zip(document)
        if not {'[Content_Types].xml', 'word/document.xml', 'META-INF/source.json', 'META-INF/source.md'} <= entries:
            raise ValueError(f'Word 文档或来源信息不完整：{path.name}')
        text = ''.join(ET.fromstring(document.read('word/document.xml')).itertext())
        if len(text.strip()) < 500 or versions['clientVersion'] not in text or 'HuoyanSampleClient' not in text:
            raise ValueError(f'Word 正文为空、版本错误或缺少真实接入内容：{path.name}')
        provenance = json.loads(document.read('META-INF/source.json'))
        expected = dict(schema=1, sourcePath=source_path, sourceSha256=digest(source), sourceNormalization='LF',
                        clientVersion=versions['clientVersion'], appVersion=versions['appVersion'],
                        versionCode=versions['versionCode'], language=language)
        if any(provenance.get(key) != value for key, value in expected.items()):
            raise ValueError(f'Word 与当前 Markdown、版本或语言不一致，请重新生成：{path.name}')
        if document.read('META-INF/source.md') != source:
            raise ValueError(f'Word 内嵌 Markdown 与规范化源码不一致：{path.name}')
        return provenance


def verify_distribution(path, jar, guides, versions, root=ROOT):
    """对照解析时生成的依赖清单及源码逐字节核对 ZIP，不接受只按前缀凑齐文件。"""
    module = root / 'huoyanSampleClient'
    source_files = {name: module / name for name in (
        'README.md', 'README.en.md', 'INTEGRATION_GUIDE.md', 'INTEGRATION_GUIDE.en.md',
        'SOURCE_ORIGINS.md', 'consumer-rules.pro', 'samples/SampleClientExample.java')}
    source_files.update({name: root / name for name in ('LICENSE', 'THIRD_PARTY_NOTICES.md')})
    for source in (root / 'docs/licenses').rglob('*'):
        if source.is_file():
            source_files[source.relative_to(root).as_posix()] = source
    source_files.update({f'docs/{guide.name}': guide for guide in guides})
    manifest_path = require_file(module / 'build/outputs/jar/runtime-dependencies.json')
    with zipfile.ZipFile(require_file(path)) as distribution:
        entries = validate_zip(distribution)
        if distribution.read(f'libs/{jar.name}') != jar.read_bytes():
            raise ValueError('ZIP 内客户端 JAR 与本次源码构建不一致')
        for name, source in source_files.items():
            if name not in entries or distribution.read(name) != require_file(source).read_bytes():
                raise ValueError(f'ZIP 中接入文档、Word、示例或许可与源码不一致：{name}')
        if distribution.read('runtime-dependencies.json') != manifest_path.read_bytes():
            raise ValueError('ZIP 运行库清单与本次解析结果不一致')
        manifest = json.loads(manifest_path.read_bytes())
        if manifest.get('schema') != 1 or manifest.get('clientVersion') != versions['clientVersion']:
            raise ValueError('运行库清单版本不正确')
        dependencies = manifest.get('dependencies', [])
        names = [entry.get('file') for entry in dependencies]
        if not names or len(names) != len(set(names)):
            raise ValueError('运行库清单为空或含重名 JAR')
        expected_libraries = {f'libs/{jar.name}'}
        coordinates = set()
        for entry in dependencies:
            name = entry.get('file', '')
            if not re.fullmatch(r'[A-Za-z0-9_.+\-]+\.jar', name) or not re.fullmatch(r'[a-f0-9]{64}', entry.get('sha256', '')):
                raise ValueError('运行库清单文件名或摘要无效')
            target = f'libs/{name}'
            if target not in entries or digest(distribution.read(target)) != entry['sha256']:
                raise ValueError(f'ZIP 运行库缺失或摘要错误：{name}')
            coordinates.add((entry.get('group'), entry.get('module')))
            expected_libraries.add(target)
        required = {
            ('com.google.code.gson', 'gson'), ('org.java-websocket', 'Java-WebSocket'),
            ('org.slf4j', 'slf4j-api'), ('com.alibaba', 'fastjson'), ('com.squareup.okhttp3', 'okhttp'),
            ('com.squareup.okio', 'okio-jvm'), ('org.jetbrains.kotlin', 'kotlin-stdlib'),
            ('org.jetbrains.kotlin', 'kotlin-stdlib-jdk8'),
        }
        if not required <= coordinates:
            raise ValueError(f'ZIP 缺少物料或人脸运行依赖：{sorted(required - coordinates)}')
        if {name for name in entries if name.startswith('libs/')} != expected_libraries:
            raise ValueError('ZIP 包含清单外运行库或重复客户端 JAR')
        allowed = set(source_files) | expected_libraries | {'runtime-dependencies.json'}
        if entries != allowed:
            raise ValueError(f'ZIP 文件集合与发布契约不一致：{sorted(entries ^ allowed)}')
        return manifest


def android_tool(name, root=ROOT):
    available = shutil.which(name)
    if available:
        return available
    sdk = os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME')
    local = root / 'local.properties'
    if not sdk and local.is_file():
        match = re.search(r'^sdk\.dir=(.+)$', local.read_text(encoding='utf-8-sig'), re.MULTILINE)
        if match:
            sdk = match.group(1).strip().replace('\\:', ':').replace('\\\\', '\\')
    if sdk:
        folders = list((pathlib.Path(sdk) / 'build-tools').glob('*'))
        folders.sort(key=lambda path: tuple(int(part) for part in re.findall(r'\d+', path.name)), reverse=True)
        for directory in folders:
            for suffix in ('', '.exe', '.bat'):
                candidate = directory / (name + suffix)
                if candidate.is_file():
                    return str(candidate)
    raise ValueError(f'缺少 Android 构建工具 {name}，请配置 ANDROID_HOME / ANDROID_SDK_ROOT 或 local.properties')


def run(command, root=ROOT):
    result = subprocess.run(command, cwd=root, text=True, encoding='utf-8', errors='replace',
                            capture_output=True, check=False)
    if result.returncode:
        raise ValueError(f'校验命令失败（{pathlib.Path(command[0]).name}）：{result.stdout}{result.stderr}')
    return result.stdout + result.stderr


def verify_apk(apk, versions, root=ROOT):
    metadata = json.loads(require_file(apk.parent / 'output-metadata.json').read_text(encoding='utf-8-sig'))
    outputs = metadata.get('elements', [])
    if (metadata.get('applicationId') != 'cc.huoyan.opensource.sample' or metadata.get('variantName') != 'release'
            or len(outputs) != 1 or outputs[0].get('versionName') != versions['appVersion']
            or outputs[0].get('versionCode') != versions['versionCode'] or outputs[0].get('outputFile') != apk.name):
        raise ValueError('APK 构建元数据与源码版本、包名或 Release 变体不一致')
    with zipfile.ZipFile(apk) as archive:
        if 'AndroidManifest.xml' not in validate_zip(archive):
            raise ValueError('APK 缺少 AndroidManifest.xml')
    badging = run([android_tool('aapt', root), 'dump', 'badging', str(apk)], root)
    package = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.MULTILINE)
    if package is None or package.groups() != ('cc.huoyan.opensource.sample', str(versions['versionCode']), versions['appVersion']):
        raise ValueError('APK 内实际包名或版本与源码、构建元数据不一致')
    if 'application-debuggable' in badging:
        raise ValueError('Release APK 不得开启 debuggable')
    signing = run([android_tool('apksigner', root), 'verify', '--verbose', '--print-certs', str(apk)], root)
    certificates = re.findall(
        r'^(?:Signer #[0-9]+|V[1-4] Signer:) certificate SHA-256 digest: ([a-fA-F0-9]{64})[ \t]*\r?$',
        signing, re.MULTILINE)
    if not certificates:
        raise ValueError('APK 未提供可验证的签名证书')
    return {'packageName': package.group(1), 'versionName': package.group(3),
            'versionCode': int(package.group(2)), 'signingCertificateSha256': certificates}


def verify_asset_directory(directory, versions):
    expected = expected_assets(versions)
    actual = {path.name for path in directory.iterdir()}
    if actual != expected or any(not path.is_file() or path.is_symlink() for path in directory.iterdir()):
        raise ValueError(f'发布目录必须恰好含六项附件：{sorted(actual ^ expected)}')
    lines = (directory / 'SHA256SUMS').read_text(encoding='utf-8').splitlines()
    hashes = {}
    for line in lines:
        match = re.fullmatch(r'([a-f0-9]{64})  ([A-Za-z0-9_.\-]+)', line)
        if match is None or match.group(2) in hashes:
            raise ValueError('SHA256SUMS 格式不正确或包含重复条目')
        hashes[match.group(2)] = match.group(1)
    if set(hashes) != expected - {'SHA256SUMS'}:
        raise ValueError('SHA256SUMS 必须且仅包含五个实际附件，不包含自身')
    for name, sha256 in hashes.items():
        if digest(require_file(directory / name).read_bytes()) != sha256:
            raise ValueError(f'附件摘要不正确：{name}')
    return hashes


def prepare(output, report, tag=None, require_clean=False, root=ROOT):
    versions = read_versions(root)
    if tag:
        check_tag(tag, versions['appVersion'])
    commit = run(['git', 'rev-parse', 'HEAD'], root).strip()
    if tag and run(['git', 'rev-parse', '--verify', f'refs/tags/{tag}^{{commit}}'], root).strip() != commit:
        raise ValueError('当前源码提交与指定 tag 不一致')
    changes = run(['git', 'status', '--porcelain', '--untracked-files=normal'], root).splitlines()
    if require_clean and changes:
        raise ValueError('发布工作树存在未提交文件，必须从已核对的 tag 提交构建')
    client = f"huoyan-sample-client-{versions['clientVersion']}"
    apk = require_file(root / f"app/build/outputs/apk/release/huoyan-sample-{versions['appVersion']}-release.apk")
    jar = require_file(root / f'huoyanSampleClient/build/outputs/jar/{client}.jar')
    used = require_file(root / f'app/src/main/libs/{client}.jar')
    distribution = require_file(root / f'huoyanSampleClient/build/distributions/{client}.zip')
    guides = [require_file(root / f'app/src/main/libs/{client}-integration-guide.{language}.docx')
              for language in ('zh-CN', 'en')]
    if used.read_bytes() != jar.read_bytes():
        raise ValueError('App 使用的 JAR 与源码构建不一致，请显式更新并提交 JAR')
    if any((root / 'app/src/main/libs' / name).exists() for name in (
            'huoyan-sdk-client-2.0.0.jar', 'huoyan-receipt-client-2.1.0.jar')):
        raise ValueError('源码仍包含旧识物或收菜通信 JAR')
    apk_info = verify_apk(apk, versions, root)
    verify_jar(jar, versions['clientVersion'])
    provenance = [verify_word(guide, language, versions, root) for guide, language in zip(guides, ('zh-CN', 'en'))]
    dependencies = verify_distribution(distribution, jar, guides, versions, root)
    assets = [apk, distribution, jar, *guides]
    output.mkdir(parents=True, exist_ok=True)
    expected = expected_assets(versions)
    if any(path.name not in expected or not path.is_file() or path.is_symlink() for path in output.iterdir()):
        raise ValueError('附件目录包含非本次构建文件，请使用独立输出目录')
    if report == output or output in report.parents:
        raise ValueError('校验报告必须位于六附件目录之外')
    for source in assets:
        target = output / source.name
        if source.resolve() != target.resolve():
            shutil.copyfile(source, target)
    checksums = ''.join(f'{digest((output / source.name).read_bytes())}  {source.name}\n'
                        for source in sorted(assets, key=lambda source: source.name))
    with (output / 'SHA256SUMS').open('w', encoding='utf-8', newline='\n') as handle:
        handle.write(checksums)
    hashes = verify_asset_directory(output, versions)
    evidence = dict(schema=1, sourceCommit=commit, sourceDirty=bool(changes), sourceChanges=changes,
                    tag=tag, versions=versions, apk=apk_info, wordSources=provenance,
                    runtimeDependencies=dependencies['dependencies'], assetSha256=hashes,
                    checksumSha256=digest((output / 'SHA256SUMS').read_bytes()))
    report.parent.mkdir(parents=True, exist_ok=True)
    with report.open('w', encoding='utf-8', newline='\n') as handle:
        handle.write(json.dumps(evidence, ensure_ascii=False, indent=2) + '\n')
    print(f"源码 {commit}；App {versions['appVersion']} / code {versions['versionCode']} / JAR {versions['clientVersion']}")
    print(f'已核对签名、真实 APK、JAR、双 Word、ZIP 运行库、文档及摘要；六项附件：{output}')
    for name in sorted(expected):
        print(f'{name}\t{(output / name).stat().st_size} bytes')
    print(f'校验记录：{report}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=pathlib.Path, default=ROOT / 'build/distributions/release')
    parser.add_argument('--report', type=pathlib.Path, default=ROOT / 'build/reports/release-verification.json')
    parser.add_argument('--tag', help='发布已有版本 tag 时必须与源码默认 App 版本一致')
    parser.add_argument('--require-clean', action='store_true', help='拒绝未提交的发布源码')
    parser.add_argument('--verify-assets-only', action='store_true', help='下载附件后仅核对六项文件集合和五条摘要')
    args = parser.parse_args()
    try:
        if args.verify_assets_only:
            versions = read_versions()
            if args.tag:
                check_tag(args.tag, versions['appVersion'])
            verify_asset_directory(args.output.resolve(), versions)
            print('六项发布附件及五条 SHA-256 校验通过')
        else:
            prepare(args.output.resolve(), args.report.resolve(), args.tag, args.require_clean)
    except (ValueError, KeyError, OSError, zipfile.BadZipFile, ET.ParseError) as error:
        parser.exit(1, f'发布校验失败：{error}\n')


if __name__ == '__main__':
    main()
