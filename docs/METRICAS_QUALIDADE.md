# Métricas comparativas de qualidade

Coleta: 29/11/2026, BRT. Responsável: João Hugo, Função 5.
Dados completos: [metricas.json](evidencias/qualidade/metricas.json).

## Versões comparadas

1. Legado: `8f9d3e4`, preservado na `main`.
2. Integração recebida: `a40fea3`, antes desta contribuição de qualidade.
3. Código inicial de qualidade: `b04a025`; rodada final em `fix/integration-validation`, baseada em `80b5a78`. O JSON identifica a árvore de trabalho pelo SHA-256 das fontes de produção; seu HEAD é o commit base existente no momento da coleta anterior ao commit das evidências.

## Contadores observados

| Indicador | Legado | Integração recebida | Qualidade |
|---|---:|---:|---:|
| Testes da suíte nativa | 0 (`NO-SOURCE`) | 40 | 97 |
| Falhas/erros/ignorados na suíte nativa | Não se aplica | 0 / 0 / 0 | 0 / 0 / 0 |
| Cobertura de linhas do Java de produção | Não disponível | 232/781 = 29,71% | 543/783 = 69,35% |
| Cobertura de decisões do Java de produção | Não disponível | 54/212 = 25,47% | 131/214 = 61,21% |
| Blocos de scriptlet executável na view de horas | 8 | 0 | 0 |
| Instanciações diretas de DAO na view de horas | 4 | 0 | 0 |
| Instanciações diretas de DAO no controlador | Não se aplica | 4 | 4, no construtor de compatibilidade |
| Complexidade lexical de `formatDateTimeVerbose` | 7 | 2 | 2 |
| Complexidade lexical de `findByCustomerId` | 2 | 1 | 1 |
| Complexidade lexical de `findByUserId` | 2 | 1 | 1 |
| Complexidade lexical do helper `findByForeignKey` | Não existe | 2 | 2 |
| Complexidade lexical da preparação de horas recentes | Na JSP | 11 em `loadRecentHours` | 11 em `prepareRows` |
| Proxy de tokens repetidos em janelas de 50 | 1447/7047 = 20,53% | 1597/9009 = 17,73% | 1664/9328 = 17,84% |

O total de linhas instrumentadas depende da estrutura compilada; os denominadores foram publicados para evitar comparar somente percentuais. O aumento da cobertura também decorre da ampliação da suíte. Não se atribui todo o ganho a uma mudança estrutural.

O proxy de repetição é ligeiramente superior ao da integração inicial, com a explicitação das dependências e seus contratos. O número absoluto de tokens repetidos também aumentou no conjunto das refatorações. A extração para `RecentHoursService` mantém a complexidade do processamento em 11; a melhoria demonstrada é sua execução isolada sem HTTP/banco, e não a eliminação dessas decisões. A rodada intermediária com 88 testes havia obtido 69,23% de linhas; ela não deve ser confundida com a rodada atual.

## Método reproduzível

```powershell
.\gradlew.bat build --console=plain
python scripts/quality/run_baseline_checks.py
python scripts/quality/collect_metrics.py
```

O coletor usa os mesmos commits fixos, o código de produção do diretório atual e os XMLs reais de JUnit/JaCoCo. `run_baseline_checks.py` aplica JaCoCo por um init script somente nos snapshots temporários; não modifica a configuração histórica da `main` ou de `refactored`.

- **Complexidade lexical:** 1 mais as ocorrências de `if`, `for`, `while`, `catch`, `case`, ternários, `&&` e `||` no método, ignorando comentários e literais. Inclui decisões de lambdas no método externo. É uma contagem justificada de código, com limitações de análise lexical, e não uma análise AST. Sua convenção inclui `catch`, diferentemente do contador de complexidade do JaCoCo. Ao extrair métodos, deve-se avaliar também o helper e o conjunto do fluxo; mover decisões para outra classe não as remove.
- **Repetição:** tokens do Java de produção, sem comentários ou literais; marca-se a união dos tokens de janelas idênticas de 50 tokens que se repetem. Boilerplate e repetições legítimas entram no denominador. Não é o percentual de linhas duplicadas de Sonar/CPD, nem comprova que toda repetição deva ser removida.
- **Acoplamento:** contagem de `new ...DAO(...)` no escopo identificado. A view deixou de conhecer DAOs; o controlador mantém criação de dependências em seu construtor público e permite substituição por construtor adicional. Não se afirma desacoplamento global nem uso de interfaces de repositório.
- **Cobertura:** JaCoCo 0.8.13 sobre classes Java de produção. A JSP gerada pelo Liberty e testes HTTP externos não são instrumentados nessa coleta. Nenhuma classe de produção foi excluída do denominador do relatório para elevar o percentual.
- **Documentação/manutenibilidade:** evidência qualitativa na separação HTTP/preparação, injeção do relógio, instruções de reprodução, rastreabilidade e registro dos defeitos. Não foi calculado índice numérico de manutenibilidade.

## Cobertura dos componentes priorizados

| Componente | Linhas | Decisões |
|---|---:|---:|
| HoursController | 87/87 = 100% | 16/16 = 100% |
| RecentHoursService | 38/38 = 100% | 20/20 = 100% |
| DateTimeUtils | 26/27 = 96,30% | 7/8 = 87,50% |

Os oito métodos públicos de `DateTimeUtils` são exercitados. A decisão `dayOfWeek >= 1` é sempre verdadeira para datas válidas de Joda-Time, e o construtor utilitário implícito não é chamado pela suíte. Os percentuais são relatados sem criar entradas impossíveis para alcançar 100%.

Não há medição de cobertura original para converter em “0%”: não existia suíte nativa. Os 15 testes comuns executados posteriormente sobre o snapshot são identificados separadamente como harness de caracterização.
