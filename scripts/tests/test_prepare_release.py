"""发布门禁回归只使用合成附件，不构建 Android、不访问远端或真实签名。"""

import importlib.util
import io
import json
import os
import pathlib
import tempfile
import unittest
import zipfile
from unittest import mock


ROOT = pathlib.Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location('prepare_release', ROOT / 'scripts/prepare-release.py')
RELEASE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(RELEASE)
VERSIONS = dict(appVersion='2.0.0', versionCode=1, clientVersion='2.0.0')


def archive_bytes(entries):
    result = io.BytesIO()
    with zipfile.ZipFile(result, 'w') as archive:
        for name, value in entries.items():
            # 显式保留测试路径，Windows 的 ZipInfo 构造器否则会先把反斜线改成斜线。
            entry = zipfile.ZipInfo()
            entry.filename = name
            archive.writestr(entry, value)
    return result.getvalue()


class ReleaseGateTest(unittest.TestCase):
    def setUp(self):
        directory = pathlib.Path(os.environ.get('TEST_ARTIFACTS_DIR', ROOT / 'build/tmp/release-script-tests'))
        directory.mkdir(parents=True, exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=directory)
        self.addCleanup(self.temporary.cleanup)
        self.root = pathlib.Path(self.temporary.name)

    def put(self, name, data):
        target = self.root / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data.encode() if isinstance(data, str) else data)
        return target

    def six_assets(self):
        for name in RELEASE.expected_assets(VERSIONS) - {'SHA256SUMS'}:
            self.put(name, 'fixture:' + name)
        self.write_checksums()

    def write_checksums(self):
        rows = [f'{RELEASE.digest((self.root / name).read_bytes())}  {name}\n'
                for name in sorted(RELEASE.expected_assets(VERSIONS) - {'SHA256SUMS'})]
        self.put('SHA256SUMS', ''.join(rows))

    def test_exact_five_payloads_and_checksum_file_reject_tampering_and_extra_assets(self):
        self.six_assets()
        self.assertEqual(5, len(RELEASE.verify_asset_directory(self.root, VERSIONS)))
        self.put('huoyan-sample-client-2.0.0.jar', b'tampered')
        with self.assertRaisesRegex(ValueError, '摘要不正确'):
            RELEASE.verify_asset_directory(self.root, VERSIONS)
        self.write_checksums()
        self.put('extra.txt', 'seventh asset')
        with self.assertRaisesRegex(ValueError, '六项附件'):
            RELEASE.verify_asset_directory(self.root, VERSIONS)

    def test_checksum_file_must_not_hash_itself_or_repeat_a_payload(self):
        self.six_assets()
        content = (self.root / 'SHA256SUMS').read_text()
        self.put('SHA256SUMS', content + content.splitlines(keepends=True)[0])
        with self.assertRaisesRegex(ValueError, '重复条目'):
            RELEASE.verify_asset_directory(self.root, VERSIONS)
        self.put('SHA256SUMS', content + '0' * 64 + '  SHA256SUMS\n')
        with self.assertRaisesRegex(ValueError, '五个实际附件'):
            RELEASE.verify_asset_directory(self.root, VERSIONS)

    def test_tag_matches_source_version_and_requires_v_prefix(self):
        RELEASE.check_tag('v2.0.0', '2.0.0')
        for value in ('2.0.0', 'v2.0.1', 'v02.0.0', 'v2.0.0;command'):
            with self.assertRaises(ValueError):
                RELEASE.check_tag(value, '2.0.0')

    def test_stale_markdown_invalidates_word_even_when_its_visible_version_matches(self):
        source = self.put('huoyanSampleClient/INTEGRATION_GUIDE.md', '# 2.0.0\nHuoyanSampleClient guide')
        provenance = dict(schema=1, sourcePath=source.relative_to(self.root).as_posix(), sourceNormalization='LF',
                          sourceSha256=RELEASE.digest(source.read_bytes()), language='zh-CN', **VERSIONS)
        entries = {
            '[Content_Types].xml': '<Types/>',
            'word/document.xml': '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
                                 '<w:body><w:p><w:r><w:t>2.0.0 HuoyanSampleClient ' + 'sample ' * 100
                                 + '</w:t></w:r></w:p></w:body></w:document>',
            'META-INF/source.json': json.dumps(provenance),
            'META-INF/source.md': source.read_bytes(),
        }
        document = self.put('guide.docx', archive_bytes(entries))
        RELEASE.verify_word(document, 'zh-CN', VERSIONS, self.root)
        source.write_bytes(source.read_bytes().replace(b'\n', b'\r\n'))
        RELEASE.verify_word(document, 'zh-CN', VERSIONS, self.root)
        source.write_text('# Revised guide 2.0.0\nHuoyanSampleClient changed', encoding='utf-8')
        with self.assertRaisesRegex(ValueError, '当前 Markdown'):
            RELEASE.verify_word(document, 'zh-CN', VERSIONS, self.root)

    def test_zip_reader_rejects_duplicate_or_parent_path_entries(self):
        for name in ('../outside.txt', '/absolute.txt', 'docs\\misleading.docx'):
            with zipfile.ZipFile(io.BytesIO(archive_bytes({name: 'invalid'}))) as archive:
                with self.assertRaisesRegex(ValueError, '路径无效'):
                    RELEASE.validate_zip(archive)

    def test_apk_manifest_is_checked_independently_of_build_metadata(self):
        apk = self.put('huoyan-sample-2.0.0-release.apk', archive_bytes({'AndroidManifest.xml': b'fixture'}))
        self.put('output-metadata.json', json.dumps(dict(applicationId='cc.huoyan.opensource.sample', variantName='release',
                 elements=[dict(versionName='2.0.0', versionCode=1, outputFile=apk.name)])))
        wrong_apk = "package: name='cc.huoyan.opensource.sample' versionCode='1' versionName='1.0.0'\n"
        with mock.patch.object(RELEASE, 'android_tool', return_value='fixture-tool'), mock.patch.object(RELEASE, 'run', return_value=wrong_apk):
            with self.assertRaisesRegex(ValueError, '实际包名或版本'):
                RELEASE.verify_apk(apk, VERSIONS, self.root)

    def verified_apk(self, signing):
        apk = self.put('huoyan-sample-2.0.0-release.apk', archive_bytes({'AndroidManifest.xml': b'fixture'}))
        self.put('output-metadata.json', json.dumps(dict(applicationId='cc.huoyan.opensource.sample', variantName='release',
                 elements=[dict(versionName='2.0.0', versionCode=1, outputFile=apk.name)])))
        badging = "package: name='cc.huoyan.opensource.sample' versionCode='1' versionName='2.0.0'\n"
        with mock.patch.object(RELEASE, 'android_tool', return_value='fixture-tool'), mock.patch.object(RELEASE, 'run', side_effect=[badging, signing]):
            return RELEASE.verify_apk(apk, VERSIONS, self.root)

    def test_build_tools_34_numbered_signer_output_requires_a_complete_sha256(self):
        expected = 'a1' * 32
        result = self.verified_apk('Verifies\nSigner #1 certificate SHA-256 digest: ' + expected + '\n')
        self.assertEqual([expected], result['signingCertificateSha256'])
        for invalid in ('a' * 63, 'a' * 65, 'g' * 64):
            with self.subTest(digestLength=len(invalid)), self.assertRaisesRegex(ValueError, '可验证的签名证书'):
                self.verified_apk('Signer #1 certificate SHA-256 digest: ' + invalid + '\n')

    def test_build_tools_37_v2_signer_output_requires_a_complete_sha256(self):
        expected = 'B2' * 32
        result = self.verified_apk('Verifies\r\nV2 Signer: certificate SHA-256 digest: ' + expected + '\r\n')
        self.assertEqual([expected], result['signingCertificateSha256'])
        for invalid in ('b' * 63, 'b' * 65, 'z' * 64):
            with self.subTest(digestLength=len(invalid)), self.assertRaisesRegex(ValueError, '可验证的签名证书'):
                self.verified_apk('V2 Signer: certificate SHA-256 digest: ' + invalid + '\n')

    def test_distribution_rejects_word_drift_and_missing_runtime_libraries(self):
        client = 'huoyan-sample-client-2.0.0'
        jar = self.put('client.jar', b'same client bytes')
        guides = [self.put(f'{client}-integration-guide.{language}.docx', 'same Word bytes ' + language)
                  for language in ('zh-CN', 'en')]
        entries = {'libs/client.jar': jar.read_bytes()}
        for name in ('README.md', 'README.en.md', 'INTEGRATION_GUIDE.md', 'INTEGRATION_GUIDE.en.md',
                     'SOURCE_ORIGINS.md', 'consumer-rules.pro', 'samples/SampleClientExample.java'):
            entries[name] = self.put('huoyanSampleClient/' + name, 'same source ' + name).read_bytes()
        for name in ('LICENSE', 'THIRD_PARTY_NOTICES.md'):
            entries[name] = self.put(name, 'same notice ' + name).read_bytes()
        for guide in guides:
            entries['docs/' + guide.name] = guide.read_bytes()
        dependency = dict(file='gson-2.11.0.jar', group='com.google.code.gson', module='gson', version='2.11.0', sha256=RELEASE.digest(b'gson'))
        manifest = self.put('huoyanSampleClient/build/outputs/jar/runtime-dependencies.json',
                            json.dumps(dict(schema=1, clientVersion='2.0.0', dependencies=[dependency])))
        entries['runtime-dependencies.json'] = manifest.read_bytes()
        entries['libs/gson-2.11.0.jar'] = b'gson'
        archive = self.put('client.zip', archive_bytes(entries))
        with self.assertRaisesRegex(ValueError, '人脸运行依赖'):
            RELEASE.verify_distribution(archive, jar, guides, VERSIONS, self.root)
        entries['docs/' + guides[0].name] = b'different Word bytes'
        archive.write_bytes(archive_bytes(entries))
        with self.assertRaisesRegex(ValueError, '与源码不一致'):
            RELEASE.verify_distribution(archive, jar, guides, VERSIONS, self.root)


if __name__ == '__main__':
    unittest.main()
