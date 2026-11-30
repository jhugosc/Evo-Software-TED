# Big Bad Monolith - Evolucao de Software

Aplicacao Jakarta EE (Open Liberty) para gestao de horas faturaveis por cliente e categoria, evoluida a partir de um sistema legado monolitico JSP/JDBC com banco Apache Derby.

## Build e Testes
- Compilar e testar: ./gradlew build
- Apenas testes JUnit 5: ./gradlew test
- Gerar WAR: ./gradlew war

## Arquitetura
Sistema em modernizacao incremental sobre JDK 21 e arquitetura MVC/JSP, com documentacao em docs/ (DIAGNOSTICO_ARQUITETURA.md, DIAGRAMA_AS_IS.md, DIAGRAMA_TO_BE.md e PLANO_MODERNIZACAO.md) e utilitarios em util (DateTimeUtils).

O registro de horas usa `HoursController`, `BillingService`, `BillableHourValidator` e `RecentHoursService`. As rotas `/hours` e `/hours.jsp` são preservadas; a view fica em `WEB-INF`. Cada lançamento exige referências existentes, data não futura e quantidade maior que zero e menor ou igual a 24. Fim de semana gera aviso e permite a gravação.

## Execução e validação

O [SETUP.md](SETUP.md) descreve a execução no Windows e em Linux/macOS. O runtime Open Liberty 26.0.0.11 está fixado, e os drivers Derby são copiados para o DataSource durante o deploy. Os relatórios usam o mesmo provedor de conexão dos DAOs. Fora do contêiner, o fallback Derby permanece disponível.

```powershell
.\gradlew.bat build --console=plain
python scripts/quality/run_http_smoke.py --current-only --check-fallback
```

A suíte JUnit possui 97 testes. O ensaio HTTP verifica o WAR real com DataSource gerenciado e com fallback, incluindo cadastro de usuários e limites de meses. Relatórios locais ficam em `build/reports/`; os arquivos gerados e bancos de teste não entram no Git.

## Documentação técnica

- [Requisitos e regras](docs/CATALOGO_REQUISITOS.md).
- [Modelo e evolução de dados](docs/DER.md).
- [Arquitetura legada](docs/DIAGRAMA_AS_IS.md) e [fluxo integrado e evolução](docs/DIAGRAMA_TO_BE.md).
- [Testes e reprodução](docs/TESTES_REFATORACAO.md), [métricas](docs/METRICAS_QUALIDADE.md) e [rastreabilidade](docs/MATRIZ_RASTREABILIDADE_QUALIDADE.md).

## Origem e autoria

Este repositório é um fork de [Sourcegraph training java monolith refactor](https://github.com/sourcegraph/training-java-monolith-refactor), usado como base do exercício de Evolução de Software. O histórico preserva a autoria original e as contribuições da equipe. A `main` conserva a baseline `8f9d3e4`; a integração ocorre por PRs destinados a `refactored`.
