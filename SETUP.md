# Setup do Ambiente

## Pre-requisitos
- JDK 21 configurado em JAVA_HOME
- Git
- IntelliJ IDEA (ou IDE compativel com Gradle)

## Como Rodar
1. Clonar o repositorio e entrar na pasta do projeto.
2. Rodar `./gradlew build` (ou `.\gradlew.bat build` no PowerShell) para compilar, rodar os testes JUnit 5 e gerar o WAR.
3. Subir a aplicacao no Open Liberty com `liberty-dev.bat` (Windows), `./liberty-dev.sh` (Linux/macOS) ou `./gradlew libertyStart`.
4. Acessar http://localhost:9080/big-bad-monolith/.

## Runtime e banco

O Gradle fixa `io.openliberty:openliberty-runtime:26.0.0.11`. A distribuição completa evita depender da instalação posterior das features durante a demonstração; o primeiro download possui aproximadamente 376 MB. A tarefa `copyDerbyDrivers`, dependência do deploy, fornece ao servidor os drivers resolvidos pelo mesmo build do WAR.

O servidor usa o JNDI `jdbc/DefaultDataSource` e inicializa o esquema via `StartupListener`. Os relatórios consultam a mesma conexão dos DAOs. As opções de módulo do JDK devem ser carregadas pelo lançador nativo `server.bat`/`server`, ou pelas tarefas do plugin; executar somente `java -jar ws-server.jar` não equivale ao lançamento padrão.

As senhas do registro, keystore e LTPA são valores locais do laboratório já indicados em `server.xml`. Esta configuração descreve o ambiente didático. A aplicação não implementa endpoints REST próprios.

## Regressão e evidências

JDK 21 e Python 3.11 ou superior são suficientes para o ensaio sem gravação. A ferramenta cria diretórios e bancos isolados e fecha o servidor ao terminar.

```powershell
.\gradlew.bat build --console=plain
python scripts/quality/run_http_smoke.py --current-only --check-fallback
python scripts/quality/collect_metrics.py
```

Para comparar com o legado e gravar uma demonstração, executar o comando HTTP sem `--current-only`, adicionando `--record-video`; instalar os extras de gravação descritos em `docs/TESTES_REFATORACAO.md`. O ensaio legado é caracterização, e não aceite dos defeitos originais.

Os HTMLs, XMLs, JSONs e logs gerados estão em `build/reports/`. Não remover o banco de desenvolvimento para executar testes. A pasta `build/quality-runtime` funciona como cache do runtime para o ensaio; `clean` a remove.
