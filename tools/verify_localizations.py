"""Check source-resource completeness and Compose formatter compatibility. No network access."""
from pathlib import Path
import collections
import json
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / 'composeApp/src/commonMain/composeResources'
FORMAT = re.compile(r'%(\d+)\$([,0-9.]*[sdif])')


def resources(directory):
    result = {}
    for path in sorted(directory.glob('*.xml')):
        for element in ET.parse(path).getroot():
            if element.tag != 'string':
                continue
            key = element.attrib['name']
            if key in result:
                raise AssertionError(f'Duplicate resource: {directory.name}/{key}')
            result[key] = ''.join(element.itertext())
    return result


def verify():
    base = resources(RES / 'values')
    failures = []
    counts = {}
    models = (ROOT / 'composeApp/src/commonMain/kotlin/com/monicapass/kmp/presentation/VaultPresentationModels.kt').read_text(encoding='utf-8')
    codes = re.findall(r'\w+\("[^"\n]+", "([a-z]+)", "([A-Z]*)"\)', models)
    locales = {'values'}
    for language, region in codes:
        if language == 'en':
            continue
        generic = 'values-' + language
        exact = generic + '-r' + region
        locales.add(exact if region and (RES / exact).exists() else generic)
    # Check generic Chinese separately from the region overlay.
    if 'values-zh-rCN' in locales:
        locales.add('values-zh')
    for name in sorted(locales):
        effective = {}
        if '-r' in name:
            effective.update(resources(RES / name.split('-r')[0]))
        effective.update(resources(RES / name))
        missing = sorted(base.keys() - effective.keys())
        if missing:
            failures.append({'locale': name, 'missing': missing})
        for key in base.keys() & effective.keys():
            source = sorted(FORMAT.findall(base[key]))
            target = sorted(FORMAT.findall(effective[key]))
            if source != target:
                failures.append({'locale': name, 'key': key, 'sourceArguments': source, 'targetArguments': target})
            if re.search(r'ZXPH\d+XZ|\[L\d{3}\]', effective[key]):
                failures.append({'locale': name, 'key': key, 'error': 'unresolved translation marker'})
            if re.search(r'%(?!\d+\$)[sdif]\b', effective[key]):
                failures.append({'locale': name, 'key': key, 'error': 'unindexed Compose argument'})
        counts[name] = len(effective)
    result = {'baseKeys': len(base), 'localeKeys': counts, 'failures': failures}
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return bool(failures)


if __name__ == '__main__':
    sys.exit(verify())
