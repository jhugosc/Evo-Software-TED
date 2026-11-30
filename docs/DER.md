# Modelo de dados

DER recuperado das instruções `CREATE TABLE` de `ConnectionManager` e `LibertyConnectionManager`, com constraints exercitadas em Derby real. As duas estratégias usam o mesmo esquema; o fluxo de relatórios passa pelo mesmo provedor que os DAOs.

```mermaid
erDiagram
    CUSTOMERS ||--o{ BILLABLE_HOURS : possui
    USERS ||--o{ BILLABLE_HOURS : registra
    BILLING_CATEGORIES ||--o{ BILLABLE_HOURS : classifica
    USERS {
        BIGINT id PK
        VARCHAR255 email UK
        VARCHAR255 name
    }
    CUSTOMERS {
        BIGINT id PK
        VARCHAR255 name
        VARCHAR255 email
        VARCHAR500 address "nullable"
        TIMESTAMP created_at
    }
    BILLING_CATEGORIES {
        BIGINT id PK
        VARCHAR255 name
        VARCHAR500 description "nullable"
        DECIMAL10_2 hourly_rate
    }
    BILLABLE_HOURS {
        BIGINT id PK
        BIGINT customer_id FK
        BIGINT user_id FK
        BIGINT category_id FK
        DECIMAL8_2 hours
        VARCHAR1000 note "nullable"
        DATE date_logged
        TIMESTAMP created_at
    }
```

## Restrições e cardinalidades

- Todas as PKs são `BIGINT`, geradas como identidade a partir de 1.
- Cada lançamento possui obrigatoriamente um cliente, um usuário e uma categoria. Cada registro dessas três tabelas pode possuir zero ou vários lançamentos.
- `users.email` é obrigatório e único. O e-mail de cliente é obrigatório, mas não possui unicidade no DDL.
- `address`, `description` e `note` são os campos opcionais indicados no diagrama; os demais são `NOT NULL`.
- `hourly_rate` é `DECIMAL(10,2)` e `hours` é `DECIMAL(8,2)`; comprimentos dos textos estão indicados nos tipos do diagrama.
- O DDL não declara exclusão em cascata, histórico de tarifa ou `CHECK` para horas/tarifas positivas. A validação `0 < horas <= 24` pertence ao serviço; uma chamada direta ao DAO não recebe essa garantia.
- A FK inválida é rejeitada pelo Derby com SQLState `23503`, verificado pela suíte de integração.

As entidades Java guardam relacionamentos por IDs. A mutabilidade dos objetos não substitui constraints nem garante validação automática de seus setters.

## Evolução de dados

| Etapa | Proposta | Benefício e validação necessária |
|---|---|---|
| 1 | Centralizar o DDL e versionar migrações de esquema | Eliminar duplicação entre os dois gerenciadores; comparar metadados antes/depois e testar instalação/atualização |
| 2 | Introduzir provedor de conexão injetável para os DAOs | Reduzir estado estático e testar isolamento sem depender de uma JVM por classe |
| 3 | Padronizar exceções e transações de operações compostas | Evitar conversões inconsistentes e gravações parciais; testar rollback real |
| 4 | Avaliar constraints de domínio e índices de consulta | Confirmar regras com dados existentes antes de aplicar `CHECK`; medir consultas e impacto de escrita |
| 5 | Avaliar migração futura de banco e datas | Manter Derby nesta entrega; migrar somente com plano, custo estimado, backup e teste de equivalência |

Estas etapas são planejamento, não alterações já aplicadas ao esquema. O banco atual não foi migrado nem teve dados de desenvolvimento removidos.
