# Arquitetura integrada e evolução

O fluxo de horas já separa view, controle, validação, preparação da tabela e persistência. As setas pontilhadas representam uma proposta futura de injeção do provedor de conexão, ainda não aplicada aos DAOs. As demais JSPs conservam sua estrutura legada; os relatórios usam o mesmo provedor de conexão da aplicação.

```mermaid
flowchart TD
    Browser[Navegador] -->|HTTP hours e hours.jsp| Controller[HoursController]
    Controller -->|Encaminha atributos| View[WEB-INF views hours.jsp]
    Controller -->|Registra e valida| Billing[BillingService]
    Controller -->|Prepara tabela sem I/O| Recent[RecentHoursService]
    Controller -->|Carrega listas| DAO[DAOs]
    Billing --> Validator[BillableHourValidator]
    Billing --> DAO
    Validator --> DAO
    Validator --> Util[DateTimeUtils]
    Recent -->|Calculo decimal| Billing
    DAO --> LibertyCM[LibertyConnectionManager]
    Reports[reports.jsp] --> LibertyCM
    LibertyCM -->|JNDI disponivel| DS[DataSource gerenciado]
    LibertyCM -->|Fora do conteiner| CM[ConnectionManager embarcado]
    DS --> Derby[(Apache Derby)]
    CM --> Derby
    Listener[StartupListener] --> Init[DataInitializationService]
    Init --> DAO
    Provider[Proposta futura ConnectionProvider injetavel] -.-> DAO
```
