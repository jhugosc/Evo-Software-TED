"""Grava interações reais em Chrome headless via CDP. Extras: websocket-client e imageio-ffmpeg."""
import base64
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import tempfile
import time
import urllib.request

import imageio_ffmpeg
import websocket

from collect_metrics import ROOT, test_results, coverage


def record(base, label, output):
    chrome = shutil.which('google-chrome') or shutil.which('chromium')
    if not chrome:
        chrome = str(Path(os.environ.get('PROGRAMFILES', 'C:/Program Files')) / 'Google/Chrome/Application/chrome.exe')
    if not Path(chrome).exists():
        raise RuntimeError('Chrome/Chromium não encontrado para gravar a demo.')
    with socket.socket() as listener:
        listener.bind(('127.0.0.1', 0))
        port = listener.getsockname()[1]
    frames_dir = output / (label + '-video-frames')
    frames_dir.mkdir(exist_ok=True)
    frames = []
    connection = None
    with tempfile.TemporaryDirectory(prefix='evo-demo-profile-') as profile:
        process = subprocess.Popen([chrome, '--headless', '--disable-gpu', '--no-first-run',
                                    '--window-size=1440,1000', '--user-data-dir=' + profile,
                                    '--remote-debugging-address=127.0.0.1', '--remote-debugging-port=' + str(port), 'about:blank'],
                                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                   creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0))
        serial = 0

        def send(method, params=None):
            nonlocal serial
            serial += 1
            connection.send(json.dumps({'id': serial, 'method': method, 'params': params or {}}))
            return serial

        def receive():
            message = json.loads(connection.recv())
            if message.get('method') == 'Page.screencastFrame':
                parameters = message['params']
                frame = frames_dir / f'{len(frames):05d}.jpg'
                frame.write_bytes(base64.b64decode(parameters['data']))
                frames.append((frame, parameters['metadata']['timestamp']))
                send('Page.screencastFrameAck', {'sessionId': parameters['sessionId']})
            return message

        def call(method, params=None):
            expected = send(method, params)
            deadline = time.monotonic() + 12
            while time.monotonic() < deadline:
                try:
                    message = receive()
                    if message.get('id') == expected:
                        if 'error' in message:
                            raise RuntimeError(str(message['error']))
                        return message.get('result')
                except websocket.WebSocketTimeoutException:
                    pass
            raise TimeoutError(method)

        def pause(seconds):
            deadline = time.monotonic() + seconds
            while time.monotonic() < deadline:
                try:
                    receive()
                except websocket.WebSocketTimeoutException:
                    pass

        def evaluate(expression):
            return call('Runtime.evaluate', {'expression': expression, 'returnByValue': True})

        def caption(text):
            evaluate("(()=>{let b=document.getElementById('qa-caption');if(!b){b=document.createElement('div');"
                     "b.id='qa-caption';document.body.appendChild(b);}b.style='position:fixed;bottom:0;left:0;right:0;"
                     "padding:18px;background:#14283e;color:white;font:22px Arial;z-index:999999';b.textContent="
                     + json.dumps(text) + ';})()')

        def navigate(url, text):
            call('Page.navigate', {'url': url})
            pause(2)
            caption(text)
            pause(2)

        def submit(hours, date, note, text):
            values = {'customerId': '1', 'userId': '1', 'categoryId': '1', 'hours': hours, 'date': date, 'note': note}
            evaluate('(()=>{const values=' + json.dumps(values) + ';for(const [name,value] of Object.entries(values))'
                     '{document.querySelector(`[name="${name}"]`).value=value;}'
                     'HTMLFormElement.prototype.submit.call(document.querySelector("form"));})()')
            pause(2)
            caption(text)
            pause(2)

        try:
            deadline = time.monotonic() + 15
            while time.monotonic() < deadline:
                try:
                    targets = json.load(urllib.request.urlopen(f'http://127.0.0.1:{port}/json/list', timeout=2))
                    target = next(t for t in targets if t['type'] == 'page')
                    connection = websocket.create_connection(target['webSocketDebuggerUrl'], timeout=0.3, suppress_origin=True)
                    break
                except (OSError, StopIteration):
                    time.sleep(0.2)
            if connection is None:
                raise RuntimeError('Não foi possível conectar ao Chrome de teste.')
            call('Page.enable')
            call('Page.startScreencast', {'format': 'jpeg', 'quality': 85, 'maxWidth': 1440, 'maxHeight': 1000})
            title = 'MAIN LEGADA' if label == 'legacy' else 'BRANCH DE QUALIDADE'
            navigate(base + 'hours.jsp', title + ' | Mesma interface, WAR real executando no Liberty')
            submit('1.25', '2024-01-08', 'QA-video-valid', title + ' | Lançamento válido: 1,25 h x $150 = $187,50')
            evaluate('window.scrollTo(0,document.body.scrollHeight)')
            pause(2)
            evaluate('window.scrollTo(0,0)')
            submit('0', '2024-01-08', 'QA-video-zero', title + (' | Legado aceita zero: defeito caracterizado'
                   if label == 'legacy' else ' | Zero rejeitado pela regra já integrada'))
            if label == 'quality':
                submit('24.01', '2024-01-08', 'QA-video-over-limit',
                       title + ' | Limite confirmado: acima de 24 horas rejeitado no servidor')
            submit('1.25', '2024-01-13', 'QA-video-weekend', title + (' | Fim de semana gravado sem aviso'
                   if label == 'legacy' else ' | Fim de semana gravado com aviso'))
            if label == 'quality':
                tests = test_results(ROOT / 'build')
                current_coverage = coverage(ROOT / 'build')['project']['LINE']['percent']
                baseline_file = ROOT / 'build/reports/quality/baselines.json'
                before = json.loads(baseline_file.read_text(encoding='utf-8'))['integrated']['native_coverage']['project']['LINE']['percent'] if baseline_file.exists() else None
                comparison = f'{before}% -> {current_coverage}%' if before is not None else f'{current_coverage}%'
                navigate((ROOT / 'build/reports/tests/test/index.html').as_uri(),
                         f"QUALIDADE | {tests['tests']} testes; {tests['failures']} falhas; {tests['errors']} erros; {tests['skipped']} ignorados")
                navigate((ROOT / 'build/reports/jacoco/test/html/index.html').as_uri(),
                         'COBERTURA | Linhas do projeto: ' + comparison.replace('.', ',') + '; JSP fora deste denominador')
                pause(3)
            call('Page.stopScreencast')
        finally:
            if connection is not None:
                connection.close()
            process.terminate()
            process.wait(timeout=15)
    if len(frames) < 2:
        raise RuntimeError('Poucos frames para a gravação.')
    listing = frames_dir / 'frames.txt'
    lines = []
    for index, (frame, timestamp) in enumerate(frames):
        duration = max(0.04, frames[index + 1][1] - timestamp) if index + 1 < len(frames) else 2
        path = frame.as_posix().replace("'", "'\\''")
        lines.extend(["file '" + path + "'", 'duration ' + str(duration)])
    lines.append("file '" + frames[-1][0].as_posix().replace("'", "'\\''") + "'")
    listing.write_text('\n'.join(lines) + '\n', encoding='utf-8')
    video = output / (label + '-demo.mp4')
    subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(), '-y', '-loglevel', 'error', '-f', 'concat', '-safe', '0',
                    '-i', str(listing), '-vf', 'scale=1440:1000:force_original_aspect_ratio=decrease,pad=1440:1000:(ow-iw)/2:(oh-ih)/2',
                    '-r', '15', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-movflags', '+faststart', str(video)], check=True)
    return str(video.relative_to(ROOT))


def combine(output):
    listing = output / 'videos.txt'
    listing.write_text('\n'.join("file '" + (output / (label + '-demo.mp4')).as_posix().replace("'", "'\\''") + "'"
                                 for label in ['legacy', 'quality']) + '\n', encoding='utf-8')
    result = output / 'demo-comparativa.mp4'
    subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(), '-y', '-loglevel', 'error', '-f', 'concat', '-safe', '0',
                    '-i', str(listing), '-c', 'copy', '-movflags', '+faststart', str(result)], check=True)
    return result
