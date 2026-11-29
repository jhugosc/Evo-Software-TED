"""Compila e mede snapshots de commits em diretórios temporários; não troca nem modifica a main."""
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

from collect_metrics import ROOT, LEGACY, INTEGRATED, coverage, test_results

OUTPUT = ROOT / 'build/reports/quality'
INIT = '''
gradle.afterProject { project ->
    if (project.plugins.hasPlugin('java')) {
        project.apply plugin: 'jacoco'
        project.jacoco.toolVersion = '0.8.13'
        project.tasks.withType(Test).configureEach {
            jacoco { includes = ['com.sourcegraph.demo.bigbadmonolith.*'] }
            finalizedBy project.tasks.named('jacocoTestReport')
        }
        project.tasks.named('jacocoTestReport') { reports { xml.required = true } }
    }
}
'''


def run(command, cwd, log):
    completed = subprocess.run(command, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                               text=True, encoding='utf-8', errors='replace')
    log.write_text(completed.stdout, encoding='utf-8')
    if completed.returncode:
        raise RuntimeError('Comando falhou; consulte ' + str(log))
    return completed.stdout


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    results = {}
    for name, ref in [('legacy', LEGACY), ('integrated', INTEGRATED)]:
        print('Validando snapshot:', name, ref, flush=True)
        with tempfile.TemporaryDirectory(prefix='evo-quality-' + name + '-') as folder:
            snapshot = Path(folder)
            archive = subprocess.check_output(['git', 'archive', '--format=zip', ref], cwd=ROOT)
            with zipfile.ZipFile(io.BytesIO(archive)) as bundle:
                bundle.extractall(snapshot)
            init = snapshot / 'quality.init.gradle'
            init.write_text(INIT, encoding='utf-8')
            command = ['java', '-jar', str(ROOT / 'gradle/wrapper/gradle-wrapper.jar'),
                       '-p', str(snapshot), '-I', str(init), '--console=plain']
            run(command + ['build'], ROOT, OUTPUT / (name + '-build.log'))
            results[name] = {'ref': ref, 'native_suite': test_results(snapshot / 'build'),
                             'native_coverage': coverage(snapshot / 'build'), 'build': 'PASS'}
            war = next((snapshot / 'build/libs').glob('*.war'))
            with zipfile.ZipFile(war) as package:
                jar_name = next(n for n in package.namelist() if n.startswith('WEB-INF/lib/joda-time-') and n.endswith('.jar'))
                jar = snapshot / 'joda-time.jar'
                jar.write_bytes(package.read(jar_name))
            classpath = os.pathsep.join([str(snapshot / 'build/classes/java/main'), str(jar)])
            probe = run(['java', '-cp', classpath, str(ROOT / 'scripts/quality/DateCompatibilityProbe.java')],
                        snapshot, OUTPUT / (name + '-date-probe.log'))
            results[name]['date_probe'] = json.loads(probe.strip())
            common_test = Path('src/test/java/com/sourcegraph/demo/bigbadmonolith/util/DateTimeUtilsTest.java')
            (snapshot / common_test).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT / common_test, snapshot / common_test)
            run(command + ['test', '--tests', '*DateTimeUtilsTest', '--rerun-tasks'], ROOT,
                OUTPUT / (name + '-common-utility-tests.log'))
            results[name]['common_utility_harness'] = test_results(snapshot / 'build')
    (OUTPUT / 'baselines.json').write_text(json.dumps(results, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(OUTPUT / 'baselines.json', flush=True)


if __name__ == '__main__':
    main()
