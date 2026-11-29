"""Valida o WAR real no Liberty com bancos isolados; preserva main e ambiente de desenvolvimento."""
import argparse
from datetime import datetime, timedelta, timezone
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile

from collect_metrics import ROOT, LEGACY, git

VERSION = '26.0.0.11'
OUTPUT = ROOT / 'build/reports/quality/http'
RUNTIME = ROOT / 'build/quality-runtime'
URL = f'https://repo.maven.apache.org/maven2/io/openliberty/openliberty-runtime/{VERSION}/openliberty-runtime-{VERSION}.zip'


def runtime():
    target = RUNTIME / 'wlp'
    if (target / 'lib/features/com.ibm.websphere.appserver.servlet-6.0.mf').exists():
        return target
    RUNTIME.mkdir(parents=True, exist_ok=True)
    archive = RUNTIME / 'openliberty-runtime.zip'
    if not archive.exists():
        print('Baixando distribuição completa do Liberty (~376 MB), para evitar installFeature.', flush=True)
        urllib.request.urlretrieve(URL, archive)
    expected = urllib.request.urlopen(URL + '.sha1', timeout=30).read().decode().split()[0]
    with archive.open('rb') as download:
        actual = hashlib.file_digest(download, 'sha1').hexdigest()
    if actual != expected:
        raise RuntimeError('Checksum do runtime não confere: ' + str(archive))
    print('Extraindo runtime verificado.', flush=True)
    with zipfile.ZipFile(archive) as package:
        package.extractall(RUNTIME)
    return target


def free_port():
    with socket.socket() as connection:
        connection.bind(('127.0.0.1', 0))
        return connection.getsockname()[1]


def http(base, route, values=None):
    data = urllib.parse.urlencode(values).encode() if values is not None else None
    request = urllib.request.Request(base + route, data=data)
    try:
        with urllib.request.urlopen(request, timeout=12) as response:
            return response.status, response.read().decode('utf-8')
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode('utf-8', errors='replace')


def screenshot(url, path):
    candidates = [shutil.which('google-chrome'), shutil.which('chromium'),
                  str(Path(os.environ.get('PROGRAMFILES', 'C:/Program Files')) / 'Google/Chrome/Application/chrome.exe')]
    chrome = next((candidate for candidate in candidates if candidate and Path(candidate).is_file()), None)
    if not chrome:
        return None
    with tempfile.TemporaryDirectory(prefix='evo-quality-chrome-') as profile:
        command = [chrome, '--headless', '--disable-gpu', '--no-first-run', '--hide-scrollbars',
                   '--user-data-dir=' + profile, '--window-size=1440,1600', '--screenshot=' + str(path),
                   '--timeout=15000', url]
        subprocess.run(command, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                       timeout=40, creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0))
    return str(path.relative_to(ROOT)) if path.exists() else None


def run_server(wlp, project, label, capture, video=False):
    user_dir = Path(tempfile.mkdtemp(prefix='evo-http-' + label + '-'))
    name = 'quality-' + label
    server = user_dir / 'servers' / name
    (server / 'apps').mkdir(parents=True)
    (server / 'derby').mkdir()
    (server / 'logs').mkdir()
    war = next((project / 'build/libs').glob('*.war'))
    shutil.copyfile(war, server / 'apps' / war.name)
    with zipfile.ZipFile(war) as package:
        for entry in package.namelist():
            if entry.startswith('WEB-INF/lib/derby') and entry.endswith('.jar'):
                (server / 'derby' / Path(entry).name).write_bytes(package.read(entry))
    port, secure_port = free_port(), free_port()
    configuration = (project / 'src/main/liberty/config/server.xml').read_text(encoding='utf-8')
    configuration = configuration.replace('httpPort="9080"', f'host="127.0.0.1" httpPort="{port}"')
    configuration = configuration.replace('httpsPort="9443"', f'httpsPort="{secure_port}"')
    (server / 'server.xml').write_text(configuration, encoding='utf-8')
    env = dict(os.environ, WLP_USER_DIR=str(user_dir), WLP_OUTPUT_DIR=str(user_dir / 'servers'))
    command = ['java', '-Xmx384m', '-javaagent:' + str(wlp / 'bin/tools/ws-javaagent.jar'),
               '-Duser.timezone=America/Sao_Paulo', '-Duser.language=en', '-Duser.country=US',
               '-Dderby.system.home=' + str(server / 'derby-home'),
               '-Dderby.stream.error.file=' + str(server / 'logs/derby.log'),
               '-jar', str(wlp / 'bin/tools/ws-server.jar'), name]
    base = f'http://127.0.0.1:{port}/big-bad-monolith/'
    console_path = OUTPUT / (label + '-console.log')
    process = None
    result = {'label': label, 'cases': [], 'runtime': VERSION,
              'provisioning': 'Runtime completo; drivers Derby extraídos do WAR; mesmos server.xml e dados iniciais; portas e diretórios isolados; locale en_US e fuso America/Sao_Paulo.'}

    def check(case, passed, detail=''):
        result['cases'].append({'case': case, 'passed': bool(passed), 'detail': detail})
        print(label, case, 'PASS' if passed else 'FAIL', flush=True)

    try:
        with console_path.open('w', encoding='utf-8') as console:
            process = subprocess.Popen(command, cwd=server, env=env, stdout=console, stderr=subprocess.STDOUT,
                                       creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0))
            deadline = time.monotonic() + 120
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise RuntimeError('Liberty encerrou: ' + str(console_path))
                try:
                    status, body = http(base, 'hours.jsp')
                    if status == 200 and 'Log Billable Hours' in body:
                        break
                except (OSError, urllib.error.URLError):
                    pass
                time.sleep(0.4)
            else:
                raise RuntimeError('Timeout iniciando Liberty: ' + str(console_path))

            for page in ['index.jsp', 'customers.jsp', 'users.jsp', 'categories.jsp', 'hours.jsp', 'reports.jsp']:
                status, body = http(base, page)
                check('GET ' + page, status == 200 and 'Error loading' not in body and 'Database error' not in body)
            if label == 'quality':
                status, body = http(base, 'hours')
                check('GET rota /hours', status == 200 and 'Log Billable Hours' in body)
                status, _ = http(base, 'WEB-INF/views/hours.jsp')
                check('view protegida', status in (403, 404))

            data = dict(action='log', customerId='1', userId='1', categoryId='1', hours='1.25',
                        date='2024-02-05', note='QA-valid-187.50')
            status, body = http(base, 'hours.jsp', data)
            check('POST válido e total decimal', status == 200 and 'Hours logged successfully!' in body
                  and '187.50' in body and 'QA-valid-187.50' in body)
            (OUTPUT / (label + '-valid.html')).write_text(body, encoding='utf-8')
            if capture:
                result['screenshot'] = screenshot(base + 'hours.jsp', OUTPUT / (label + '-hours.png'))

            for field, value, marker in [('hours', '0', 'Hours must be greater than zero.'),
                                          ('date', '2099-01-01', 'Date logged cannot be in the future.')]:
                scenario = dict(data, **{field: value}, note='QA-invalid-' + field)
                _, body = http(base, 'hours.jsp', scenario)
                rejected = marker in body and 'Hours logged successfully!' not in body
                check('POST ' + field + ': comportamento observado', rejected == (label == 'quality'),
                      'Legado aceita zero/futuro; integração rejeita. Correção funcional anterior à contribuição de qualidade.')
                _, listing = http(base, 'hours.jsp')
                check('persistência de ' + field, ('QA-invalid-' + field not in listing) == (label == 'quality'))

            _, body = http(base, 'hours.jsp', dict(data, hours='abc', note='QA-malformed'))
            check('POST formato inválido', 'Error logging hours' in body and 'Hours logged successfully!' not in body)
            _, body = http(base, 'hours.jsp', dict(data, date='2024-02-10', note='QA-weekend'))
            weekend_saved = 'Hours logged successfully!' in body
            check('fim de semana: comportamento registrado', weekend_saved
                  and (('Warning: Hours logged on weekend.' in body) == (label == 'quality')),
                  'Legado grava sem aviso; integração grava com aviso. A JSP legada não acionava o BillingService.')

            if label == 'quality':
                _, body = http(base, 'hours', dict(data, note='<b>QA-escape</b>'))
                check('escape de HTML na JSP real', '&lt;b&gt;QA-escape&lt;/b&gt;' in body and '<b>QA-escape</b>' not in body)
                _, body = http(base, 'hours', dict(data, userId='999999', note='QA-missing-user'))
                check('usuário inexistente rejeitado', 'Invalid user ID.' in body and 'Hours logged successfully!' not in body)
                _, listing = http(base, 'hours')
                check('sem gravação para usuário inexistente', 'QA-missing-user' not in listing)

            if video:
                from record_browser import record
                result['video'] = record(base, label, OUTPUT)

            result['status'] = 'PASS' if all(c['passed'] for c in result['cases']) else 'FAIL'
    except Exception as error:
        result['status'] = 'ERROR'
        result['error'] = str(error)
    finally:
        if process is not None and process.poll() is None:
            # O comando stop fecha a aplicação/Derby antes de remover o diretório isolado.
            subprocess.run(['java', '-jar', str(wlp / 'bin/tools/ws-server.jar'), '--stop', name],
                           env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30,
                           creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0))
            try:
                process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                process.terminate()
                process.wait(timeout=15)
        messages = server / 'logs/messages.log'
        if messages.exists():
            shutil.copyfile(messages, OUTPUT / (label + '-messages.log'))
            log = messages.read_text(encoding='utf-8', errors='replace')
            result['database_mode'] = ('Liberty DataSource' if 'using managed DataSource' in log
                                       else 'embedded Derby fallback')
        result['isolated_server_directory'] = str(user_dir)
        # Conserva logs/banco de teste no temporário para diagnóstico; nunca os versiona.
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--screenshots', action='store_true')
    parser.add_argument('--record-video', action='store_true')
    args = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    wlp = runtime()
    results = {'executed_at_brt': datetime.now(timezone(timedelta(hours=-3))).isoformat(timespec='seconds'),
               'legacy_ref': LEGACY, 'quality_head': git('rev-parse', 'HEAD'), 'servers': []}
    with tempfile.TemporaryDirectory(prefix='evo-http-legacy-source-') as directory:
        project = Path(directory)
        with zipfile.ZipFile(io.BytesIO(subprocess.check_output(['git', 'archive', '--format=zip', LEGACY], cwd=ROOT))) as package:
            package.extractall(project)
        build = subprocess.run(['java', '-jar', str(ROOT / 'gradle/wrapper/gradle-wrapper.jar'),
                                '-p', str(project), 'war', '--console=plain'],
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding='utf-8', errors='replace')
        (OUTPUT / 'legacy-war.log').write_text(build.stdout, encoding='utf-8')
        if build.returncode:
            raise RuntimeError('Build do WAR legado falhou.')
        results['servers'].append(run_server(wlp, project, 'legacy', args.screenshots, args.record_video))
    results['servers'].append(run_server(wlp, ROOT, 'quality', args.screenshots, args.record_video))
    if args.record_video and all(s['status'] == 'PASS' for s in results['servers']):
        from record_browser import combine
        results['demo'] = str(combine(OUTPUT).relative_to(ROOT))
    (OUTPUT / 'results.json').write_text(json.dumps(results, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(OUTPUT / 'results.json', flush=True)
    if any(s['status'] != 'PASS' for s in results['servers']):
        raise SystemExit(1)


if __name__ == '__main__':
    main()
