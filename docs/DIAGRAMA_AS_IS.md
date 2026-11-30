# Diagrama da arquitetura atual (AS-IS)

O diagrama representa a baseline legada da `main`, commit `8f9d3e4`, executada no Open Liberty com Apache Derby. Ele é preservado para comparação histórica; o fluxo integrado está no diagrama TO-BE.

```mermaid
flowchart TD
    Browser[Navegador Web] -->|HTTP / JSP| JSP[Camada de Apresentacao: index, customers, users, categories, hours, reports.jsp]
    Listener[StartupListener @WebListener] -->|Inicializa dados| InitService[DataInitializationService]
    Listener -->|Verifica JNDI / Schema| LibertyCM[LibertyConnectionManager]
    Listener -->|Encerra Derby embarcado| ConnMgr[ConnectionManager - Derby Embarcado]

    JSP -->|Instancia diretamente e executa SQL/regras| DAO[Camada DAO: UserDAO, CustomerDAO, BillingCategoryDAO, BillableHourDAO]
    JSP -->|Abre conexao JDBC direta com Derby em reports.jsp| Derby[(Apache Derby)]

    BillingService -->|Instancia diretamente| DAO
    BillingService -->|Consulta datas e dias uteis| DateTimeUtils[DateTimeUtils - Joda-Time]

    DatabaseService -->|Instancia diretamente| UserDAO[UserDAO]
    DatabaseService -->|Encerra conexao| ConnMgr

    DataInitializationService -->|Instancia diretamente| DAO

    DAO -->|Obtem conexao estatica| LibertyCM
    LibertyCM -->|JNDI jdbc/DefaultDataSource ou fallback| ConnMgr
    ConnMgr -->|JDBC / DDL / DML| Derby

    DAO -.->|Usa e preenche| Entity[Camada Entity: User, Customer, BillingCategory, BillableHour]
    BillingService -.->|Manipula| Entity
```
