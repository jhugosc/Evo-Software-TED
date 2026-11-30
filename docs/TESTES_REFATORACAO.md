# Testes e validação da refatoração

Responsável: João Hugo — Função 5, Engenharia de Qualidade de Software e Testes.
Data da execução: 29/11/2026 (BRT). Rodada inicial: `refactor/quality-testability`; rodada de integração: `fix/integration-validation`, baseada em `refactored` no commit `80b5a78`.

## Referências e escopo

- Legado preservado: `main`, commit `8f9d3e4699a340addaddeb1928b7b21af57e235e`.
- Integração recebida: `a40fea34a76c16230d253b182a2474c1964ee056`.
- Refatoração de testabilidade desta contribuição: `b04a025`.
- Caracterização do utilitário e configuração de cobertura: `8d7d2a3`.
- Ambiente executado: Windows, Amazon Corretto JDK 21.0.12.1, Gradle Wrapper 8.14.2, JUnit 5.11.0, Derby 10.17.1.0, JaCoCo 0.8.13 e Open Liberty 26.0.0.11.

Os snapshots são extraídos por `git archive` para diretórios temporários. Nenhum script troca a branch ou escreve na `main`. Os testes usam Derby temporário; as execuções HTTP usam instâncias e bancos isolados. As evidências numéricas completas estão em [metricas.json](evidencias/qualidade/metricas.json), incluindo hashes, denominadores e método de cálculo.

## Reprodução

Requisito do build: JDK 21. Para os scripts de evidência, Python 3.11 ou superior.

```powershell
.\gradlew.bat build --console=plain
python scripts/quality/run_baseline_checks.py
python scripts/quality/run_http_smoke.py --current-only --check-fallback
python scripts/quality/collect_metrics.py
```

Em Linux/macOS, substituir o primeiro comando por `bash gradlew build --console=plain`. Os scripts Python invocam o mesmo Wrapper pelo JDK. É necessário possuir os dois commits históricos no clone; em clone raso, executar `git fetch --unshallow`.

Para reexecutar testes mesmo com tarefas atualizadas:

```powershell
.\gradlew.bat test --rerun-tasks --console=plain
```

Para gravar novamente a demo, instalar somente os extras opcionais da gravação e possuir Chrome/Chromium:

```powershell
python -m pip install websocket-client==1.9.2 imageio-ffmpeg==0.8.2
python scripts/quality/run_http_smoke.py --screenshots --record-video
```

O ensaio HTTP baixa uma distribuição completa e fixa do Liberty (~376 MB) de Maven Central, verifica o checksum publicado e reutiliza o cache em `build/quality-runtime`. Os drivers Derby são provisionados a partir do WAR. O ensaio usa o lançador nativo do Liberty, que carrega as opções de módulo do JDK. A rodada final passou com **DataSource gerenciado** e com **Derby embarcado** em instâncias separadas; o fallback é induzido pela retirada do DataSource somente da configuração de teste. A inicialização direta do JAR no ensaio anterior não representava o lançamento padrão.

## Resultados automatizados

| Suíte | Tipo | Testes | Falhas / erros / ignorados |
|---|---|---:|---|
| BillingServiceTest | Unitário, regras e registro com dublês | 28 | 0 / 0 / 0 |
| BillingServiceReportTest | Unitário, cálculos e relatórios do serviço | 11 | 0 / 0 / 0 |
| BillableHourDAOTest | Integração Derby, consultas e mapeamento | 5 | 0 / 0 / 0 |
| DateTimeUtilsTest | Caracterização dos oito métodos públicos | 15 | 0 / 0 / 0 |
| RecentHoursServiceTest | Unitário, preparação das horas recentes | 9 | 0 / 0 / 0 |
| HoursControllerTest | Unitário, contrato HTTP com request/response controlados | 14 | 0 / 0 / 0 |
| BillingPersistenceIntegrationTest | Integração serviço–validador–DAOs–Derby | 12 | 0 / 0 / 0 |
| DateTimeUtilsRegressionTest | Fuso e contrato de exceção da versão corrigida | 3 | 0 / 0 / 0 |
| **Total** | | **97** | **0 / 0 / 0** |

Foram acrescentados 57 testes aos 40 recebidos dos integrantes de serviços e persistência, dos quais nove pertencem à rodada final. A autoria dos testes anteriores permanece preservada. Os 15 testes comuns do utilitário também passaram, sem alteração, sobre snapshots do legado e da integração. Os testes específicos da correção ficam em outra classe e não são impostos ao contrato histórico. Esse ensaio adicional não transforma a suíte nativa da `main` em uma suíte existente: originalmente, a tarefa retorna `NO-SOURCE`.

Cada classe de teste executa em uma JVM própria (`forkEvery = 1`), pois os gerenciadores de conexão legados mantêm inicialização estática de banco. Os testes de integração usam dados independentes por cenário e encerram o Derby ao final.

## Validação HTTP do WAR real

O ensaio inicial executou 13 checks de caracterização no legado e 18 na versão de qualidade. A rodada final executa **28 checks por modo de banco**, incluindo regressão de usuários, três períodos mensais, cobrança e resumo de receitas. Os resultados esperados de caracterização registram explicitamente defeitos do legado; um check de caracterização aprovado não significa que o comportamento legado seja o requisito desejado.

| Cenário | Legado (`main`) | Versão de qualidade |
|---|---|---|
| GET das seis páginas | HTTP 200, dados carregados | HTTP 200, dados carregados |
| Lançamento de 1,25 h a $150/h | Salva; exibe $187.50 | Salva; exibe $187.50 |
| POST com zero horas | Aceita e persiste | Rejeita, sem persistir |
| POST com data futura | Aceita e persiste | Rejeita, sem persistir |
| POST com horas não numéricas | Exibe erro | Exibe erro |
| Fim de semana | Salva sem aviso | Salva com aviso |
| Rotas `/hours` e `/hours.jsp` | JSP original | Ambas funcionam |
| Acesso direto à view em WEB-INF | Não se aplica | Bloqueado com HTTP 403/404 |
| Descrição com HTML | Fora do aceite de segurança legado | `c:out` escapa o conteúdo |
| Usuário inexistente | Fora do recorte de comparação | Rejeitado, sem persistência |
| Quantidade de 24 horas | Fora do novo contrato de comparação | Aceita; 24.01 é rejeitado sem gravar |
| Cadastro de usuário | Defeito de nome/e-mail caracterizado anteriormente | Campos corretos no HTML após POST |
| Fevereiro de 2024/2025 e abril de 2024 | Intervalo com dia 31 no legado | Inclui último dia real e exclui primeiro dia seguinte |
| Cobrança e receita | Conexão JDBC própria no legado | Mesmo banco dos DAOs, em ambos os modos |

A JSP original não utiliza a validação do `BillingService`; grava diretamente pelo DAO. As validações de zero/futuro e o aviso de fim de semana são correções já presentes na integração recebida. O responsável pelo repositório confirmou essas regras e exigiu máximo de 24 horas no servidor em 29/11/2026; a decisão está refletida no catálogo.

Os testes do controlador não compilam JSP. O ensaio HTTP complementar é que exercita o contêiner, o mapeamento de rotas, JSTL, o escape HTML e o banco real.

## Artefatos gerados e navegação

- `build/reports/tests/test/index.html`: relatório JUnit.
- `build/reports/jacoco/test/html/index.html`: cobertura navegável.
- `build/reports/jacoco/test/jacocoTestReport.xml`: contadores brutos.
- `build/reports/quality/baselines.json`: builds, suíte nativa e caracterização nos snapshots.
- `build/reports/quality/http/results.json`: cenários HTTP, modo de banco e defeitos observados.
- `build/reports/quality/http/demo-comparativa.mp4`: gravação real do Chrome, sem narração.
- `build/reports/quality/http/*-messages.log`: logs completos do Liberty.
- [Métricas e limitações](METRICAS_QUALIDADE.md).
- [Rastreabilidade requisito–código–teste](MATRIZ_RASTREABILIDADE_QUALIDADE.md).

O build exige 90% de linhas e 80% de decisões da classe nova `RecentHoursService`; o resultado observado é 100% nos dois contadores. O legado completo não recebeu um limite artificial de 100%. O workflow executa build, cobertura e regressão HTTP nos dois modos de banco em branches `fix/*`, `refactor/*` e PRs destinados a `refactored`.

## Limites do aceite

Não foram medidos desempenho, concorrência ou carga. Não houve auditoria completa de segurança. O build e a validação HTTP em Windows foram executados; o resultado remoto acompanha o commit publicado no GitHub Actions. Cobertura de Java não mede JSP gerada, correção de requisitos ou ausência de defeitos. O aceite se restringe aos cenários e componentes explicitamente exercitados.
