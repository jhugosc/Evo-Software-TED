"""Valida o WAR real no Liberty com bancos isolados; preserva main e ambiente de desenvolvimento."""
import argparse
from datetime import datetime, timedelta, timezone
import hashlib
import io
import json
import os
import re
from decimal import Decimal
import xml.etree.ElementTree as ET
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


def server_command(wlp, action, name):
    if os.name == 'nt':
        return [str(wlp / 'bin/server.bat'), action, name]
    return ['bash', str(wlp / 'bin/server'), action, name]


def regression_checks(base, check, output):
    name, email = 'QA Regression User', 'qa-regression@example.test'
    status, body = http(base, 'users.jsp', dict(action='add', name=name, email=email))
    check('cadastro preserva nome e email', status == 200 and re.search(
        r'<td>' + re.escape(name) + r'</td>\s*<td>' + re.escape(email) + r'</td>', body) is not None)
    customer = 'QA Monthly Regression'
    _, body = http(base, 'customers.jsp', dict(action='add', name=customer, email='qa-monthly@example.test', address='QA'))
    match = re.search(r'<td>(\d+)</td>\s*<td>' + customer + r'</td>', body)
    if not match:
        raise RuntimeError('Cliente de regressão não foi cadastrado.')
    customer_id = match.group(1)
    for year, month, last, following, quantity in [
            (2024, 2, '2024-02-29', '2024-03-01', '2'),
            (2024, 4, '2024-04-30', '2024-05-01', '3'),
            (2025, 2, '2025-02-28', '2025-03-01', '4')]:
        for date, hours in [(last, quantity), (following, '1')]:
            _, entry = http(base, 'hours', dict(action='log', customerId=customer_id, userId='1',
                categoryId='1', hours=hours, date=date, note='QA regression ' + date))
            if 'Hours logged successfully!' not in entry:
                raise RuntimeError('Fixture mensal não foi gravada: ' + date)
        status, body = http(base, f'reports.jsp?reportType=monthly&year={year}&month={month:02}')
        (output / f'monthly-{year}-{month:02}.html').write_text(body, encoding='utf-8')
        row = re.search(r'<td>' + customer + r'</td>\s*<td[^>]*>([^<]+)</td>\s*<td[^>]*>\$([^<]+)', body)
        amount = Decimal(row.group(2).replace(',', '')) if row else None
        expected = Decimal(quantity) * Decimal('150.00')
        check(f'relatório mensal {year}-{month:02}', status == 200 and amount == expected,
              f'Esperado {expected}; obtido {amount}; exclui {following}.')
    status, body = http(base, 'reports.jsp?reportType=customer&customerId=' + customer_id)
    check('cobrança usa o mesmo banco dos lançamentos', status == 200 and customer in body
          and '$1,800.00' in body and 'Error generating' not in body)
    status, body = http(base, 'reports.jsp?reportType=revenue')
    check('resumo de receitas usa o mesmo banco', status == 200 and customer in body
          and '$1,800.00' in body and 'Error generating' not in body)


def run_server(wlp, project, label, capture, video=False, force_fallback=False):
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
    if force_fallback:
        xml = ET.fromstring(configuration)
        for datasource in xml.findall('dataSource'):
            xml.remove(datasource)
        configuration = ET.tostring(xml, encoding='unicode')
    (server / 'server.xml').write_text(configuration, encoding='utf-8')
    options = (project / 'src/main/liberty/config/jvm.options').read_text(encoding='utf-8')
    options = re.sub(r'(?m)^-Dderby.system.home=.*$', '-Dderby.system.home=' + (server / 'derby-home').as_posix(), options)
    options = re.sub(r'(?m)^-Dderby.stream.error.file=.*$', '-Dderby.stream.error.file=' + (server / 'logs/derby.log').as_posix(), options)
    options += '\n-Duser.timezone=America/Sao_Paulo\n-Duser.language=en\n-Duser.country=US\n'
    (server / 'jvm.options').write_text(options, encoding='utf-8')
    env = dict(os.environ, WLP_USER_DIR=str(user_dir), WLP_OUTPUT_DIR=str(user_dir / 'servers'),
               ltpa_keys_password='qa-development-only')
    command = server_command(wlp, 'run', name)
    base = f'http://127.0.0.1:{port}/big-bad-monolith/'
    console_path = OUTPUT / (label + '-console.log')
    process = None
    result = {'label': label, 'cases': [], 'runtime': VERSION,
              'provisioning': 'Lançador nativo do Liberty com opções de JDK; drivers do WAR; portas e bancos isolados; locale en_US, fuso America/Sao_Paulo.',
              'requested_database_mode': 'embedded' if force_fallback else 'managed'}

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
                _, body = http(base, 'hours', dict(data, hours='24', note='QA-exact-limit'))
                check('aceita exatamente 24 horas', 'Hours logged successfully!' in body)
                _, body = http(base, 'hours', dict(data, hours='24.01', note='QA-over-limit'))
                check('rejeita mais de 24 horas no servidor', 'Hours cannot exceed 24.' in body
                      and 'Hours logged successfully!' not in body)
                _, body = http(base, 'hours')
                check('limite excedido não é persistido', 'QA-over-limit' not in body)
                regression_checks(base, check, OUTPUT)

                log = (server / 'logs/messages.log').read_text(encoding='utf-8', errors='replace')
                managed = 'using managed DataSource' in log
                check('modo de banco solicitado foi exercitado', managed != force_fallback)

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
            subprocess.run(server_command(wlp, 'stop', name),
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
    global OUTPUT
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--screenshots', action='store_true')
    parser.add_argument('--record-video', action='store_true')
    parser.add_argument('--current-only', action='store_true', help='Valida somente o código atual, sem reconstruir o legado.')
    parser.add_argument('--check-fallback', action='store_true', help='Repete a validação atual sem o DataSource JNDI.')
    args = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    wlp = runtime()
    results = {'executed_at_brt': datetime.now(timezone(timedelta(hours=-3))).isoformat(timespec='seconds'),
               'legacy_ref': LEGACY, 'quality_head': git('rev-parse', 'HEAD'), 'servers': []}
    root_output = OUTPUT
    if not args.current_only:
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
    if args.record_video and not args.current_only and all(s['status'] == 'PASS' for s in results['servers']):
        from record_browser import combine
        results['demo'] = str(combine(OUTPUT).relative_to(ROOT))
    elif args.record_video and args.current_only:
        results['demo'] = results['servers'][-1].get('video')
    if args.check_fallback:
        OUTPUT = root_output / 'embedded'
        OUTPUT.mkdir(exist_ok=True)
        results['servers'].append(run_server(wlp, ROOT, 'quality', False, force_fallback=True))
        OUTPUT = root_output
    (OUTPUT / 'results.json').write_text(json.dumps(results, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(OUTPUT / 'results.json', flush=True)
    if any(s['status'] != 'PASS' for s in results['servers']):
        raise SystemExit(1)


if __name__ == '__main__':
    main()
