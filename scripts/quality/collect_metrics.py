"""Métricas locais reproduzíveis. Somente biblioteca padrão do Python 3.9+."""
import argparse
from collections import defaultdict
from datetime import datetime, timedelta, timezone
import hashlib
import json
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
JAVA_ROOT = 'src/main/java/com/sourcegraph/demo/bigbadmonolith/'
LEGACY = '8f9d3e4699a340addaddeb1928b7b21af57e235e'
INTEGRATED = 'a40fea34a76c16230d253b182a2474c1964ee056'
MASK = re.compile(r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*[\s\S]*?\*/')
TOKEN = re.compile(r'[A-Za-z_$][\w$]*|\d+(?:\.\d+)?|&&|\|\||==|!=|<=|>=|->|\S')


def git(*args):
    return subprocess.check_output(['git', *args], cwd=ROOT, text=True, encoding='utf-8').strip()


def mask(source):
    return MASK.sub(lambda m: ''.join('\n' if c == '\n' else ' ' for c in m.group()), source)


def complexity(source):
    code = mask(source)
    decisions = len(re.findall(r'\b(?:if|for|while|catch|case)\b|&&|\|\||\?(?![.?])', code))
    return {'complexity_lexical': 1 + decisions, 'decisions': decisions}


def method(source, name):
    code = mask(source)
    pattern = r'\b' + re.escape(name) + r'\s*\([^;{}]*\)\s*(?:throws\s+[\w.,\s]+)?\s*\{'
    match = re.search(pattern, code)
    if not match:
        return None
    start = match.end() - 1
    depth = 0
    for end in range(start, len(code)):
        depth += (code[end] == '{') - (code[end] == '}')
        if depth == 0:
            return source[start:end + 1]
    raise ValueError('Método sem fechamento: ' + name)


def sources(ref=None):
    if ref:
        paths = git('ls-tree', '-r', '--name-only', ref).splitlines()
        return {p: git('show', ref + ':' + p) for p in paths
                if p.startswith('src/main/') and p.endswith(('.java', '.jsp'))}
    return {p.relative_to(ROOT).as_posix(): p.read_text(encoding='utf-8')
            for p in (ROOT / 'src/main').rglob('*') if p.suffix in ('.java', '.jsp')}


def duplicate_tokens(files, width=50):
    streams = {p: TOKEN.findall(mask(s)) for p, s in files.items() if p.endswith('.java')}
    windows = defaultdict(list)
    for path, tokens in streams.items():
        for index in range(len(tokens) - width + 1):
            windows[tuple(tokens[index:index + width])].append((path, index))
    marked = defaultdict(set)
    for occurrences in windows.values():
        if len(occurrences) > 1:
            for path, index in occurrences:
                marked[path].update(range(index, index + width))
    total = sum(map(len, streams.values()))
    repeated = sum(map(len, marked.values()))
    return {'window_tokens': width, 'total_tokens': total, 'repeated_tokens': repeated,
            'repeated_token_ratio': round(repeated / total, 4) if total else 0}


def measure(files):
    selected = {
        'util/DateTimeUtils.java': ['formatDateTimeVerbose', 'formatForDisplay', 'isWorkingDay'],
        'dao/BillableHourDAO.java': ['findByCustomerId', 'findByUserId', 'findByForeignKey'],
        'controller/HoursController.java': ['doGet', 'doPost', 'registerHours', 'loadPageData', 'loadRecentHours'],
        'service/RecentHoursService.java': ['prepareRows'],
    }
    methods = {}
    for relative, names in selected.items():
        source = files.get(JAVA_ROOT + relative, '')
        for name in names:
            body = method(source, name)
            if body is not None:
                methods[relative + '#' + name] = complexity(body)
    view = files.get('src/main/webapp/hours.jsp', files.get('src/main/webapp/WEB-INF/views/hours.jsp', ''))
    return {
        'production_java_files': sum(p.endswith('.java') for p in files),
        'methods': methods,
        'hours_view_scriptlet_blocks': len(re.findall(r'<%(?![@=!])', view)),
        'hours_view_dao_instantiations': len(re.findall(r'new\s+\w+DAO\s*\(', view)),
        'hours_controller_dao_instantiations': len(re.findall(r'new\s+\w+DAO\s*\(',
                    files.get(JAVA_ROOT + 'controller/HoursController.java', ''))),
        'duplication_proxy': duplicate_tokens(files),
    }


def test_results(build):
    suites = []
    for path in sorted((build / 'test-results/test').glob('TEST-*.xml')):
        suite = ET.parse(path).getroot()
        suites.append({key: (suite.attrib[key] if key == 'name' else int(suite.attrib.get(key, 0)))
                       for key in ['name', 'tests', 'failures', 'errors', 'skipped']})
    return {'suites': suites, **{key: sum(s[key] for s in suites)
                                for key in ['tests', 'failures', 'errors', 'skipped']}}


def coverage(build):
    path = build / 'reports/jacoco/test/jacocoTestReport.xml'
    if not path.exists():
        return None
    root = ET.parse(path).getroot()

    def counters(element):
        result = {}
        for node in element.findall('counter'):
            missed, covered = int(node.attrib['missed']), int(node.attrib['covered'])
            result[node.attrib['type']] = {'missed': missed, 'covered': covered,
                                          'percent': round(100 * covered / (missed + covered), 2)
                                          if missed + covered else None}
        return result

    return {'project': counters(root), 'classes': {c.attrib['name']: counters(c) for c in root.findall('.//class')}}


def collect(output):
    report = ROOT / 'build/reports/jacoco/test/jacocoTestReport.xml'
    java_files = list((ROOT / 'src').rglob('*.java'))
    if not report.exists() or any(p.stat().st_mtime > report.stat().st_mtime for p in java_files):
        raise SystemExit('Relatórios ausentes ou anteriores ao código: execute o build completo antes da coleta.')
    files = sources()
    digest = hashlib.sha256()
    for path, source in sorted(files.items()):
        digest.update(path.encode() + b'\0' + source.replace('\r\n', '\n').encode() + b'\0')
    result = {
        'collected_at_brt': datetime.now(timezone(timedelta(hours=-3))).isoformat(timespec='seconds'),
        'method': {
            'complexity': '1 + if, for, while, catch, case, ternário, && e ||; comentários/literais ignorados; inclui lambdas no método externo; estimativa lexical, não AST',
            'duplication': 'União de tokens em janelas idênticas de 50 tokens no Java de produção; comentários/literais ignorados; indicador aproximado, não percentual de linhas duplicadas de CPD/Sonar',
            'coverage': 'JaCoCo 0.8.13; Java compilado de produção; JSP gerada pelo servidor não integra o denominador',
        },
        'legacy': {'ref': LEGACY, **measure(sources(LEGACY))},
        'integrated_before_quality': {'ref': INTEGRATED, **measure(sources(INTEGRATED))},
        'quality_worktree': {'head': git('rev-parse', 'HEAD'), 'branch': git('branch', '--show-current'),
                             'production_source_sha256': digest.hexdigest(), **measure(files),
                             'tests': test_results(ROOT / 'build'), 'coverage': coverage(ROOT / 'build')},
    }
    baseline = ROOT / 'build/reports/quality/baselines.json'
    if baseline.exists():
        result['baseline_executions'] = json.loads(baseline.read_text(encoding='utf-8'))
    http = ROOT / 'build/reports/quality/http/results.json'
    if http.exists():
        execution = json.loads(http.read_text(encoding='utf-8'))
        for server in execution['servers']:
            server.pop('isolated_server_directory', None)
            server.pop('known_issues', None)
        result['http_validation'] = execution
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(output)
    print('Testes:', result['quality_worktree']['tests']['tests'])
    print('Cobertura de linhas:', result['quality_worktree']['coverage']['project']['LINE'])


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=ROOT / 'build/reports/quality/metrics.json')
    collect(parser.parse_args().output)
