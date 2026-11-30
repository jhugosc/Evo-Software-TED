# Catálogo de requisitos do sistema

Escopo: funcionalidades recuperadas do código e do comportamento executado do Big Bad Monolith. Atores observados: operador da interface e funcionário identificado pela entidade `User`. Não há evidência de perfis de autorização distintos na aplicação; o registro local do Liberty não estabelece, por si só, essas regras.

## Requisitos funcionais observados

| ID | Funcionalidade e critério de aceitação | Implementação / evidência |
|---|---|---|
| RF01 | Exibir quantidades de clientes e usuários e receita no dashboard | `index.jsp`; smoke HTTP |
| RF02 | Cadastrar e listar clientes com nome, e-mail e endereço opcional | `customers.jsp`, `CustomerDAO`; preparação e listagem no ensaio HTTP |
| RF03 | Excluir cliente quando as referências do banco permitirem | `customers.jsp`, `CustomerDAO.delete`; operação via GET é dívida legada |
| RF04 | Cadastrar e listar funcionários, preservando nome e e-mail | `users.jsp`, `UserDAO`; regressão HTTP de cadastro |
| RF05 | Cadastrar/listar categorias e alterar seu valor por hora | `categories.jsp`, `BillingCategoryDAO`; listagem por smoke; cadastro/alteração seguem o código legado |
| RF06 | Registrar horas para cliente, funcionário e categoria existentes | `HoursController`, `BillingService.registerBillableHour`; testes unitários, Derby e HTTP |
| RF07 | Validar os limites, a data e as referências antes de persistir | `BillableHourValidator`; RN01–RN04, testes de integração e HTTP |
| RF08 | Exibir avisos sem impedir o registro válido em fim de semana | RN04; mensagem de sucesso e aviso no ensaio HTTP |
| RF09 | Listar até vinte lançamentos recentes válidos, em ordem decrescente de data e criação | `RecentHoursService.prepareRows`; testes unitários |
| RF10 | Gerar cobrança por cliente com horas e total | `reports.jsp?reportType=customer`; teste HTTP com dados controlados |
| RF11 | Gerar resumo mensal contendo somente o mês/ano escolhido | `reports.jsp?reportType=monthly`; fevereiro comum/bissexto e abril, excluindo o mês seguinte |
| RF12 | Gerar resumo de receita por cliente e categoria | `reports.jsp?reportType=revenue`; ensaio HTTP sobre o mesmo banco dos lançamentos |
| RF13 | Manter as rotas `/hours` e `/hours.jsp` para o fluxo de registro | `@WebServlet`; teste de contrato e HTTP |
| RF14 | Inicializar dados demonstrativos quando não existirem usuários | `StartupListener`, `DataInitializationService`; inicialização de instâncias isoladas |

## Regras de negócio e contratos

As regras RN01–RN04 foram confirmadas pelo responsável pelo repositório em 29/11/2026. O limite superior de 24 horas foi uma decisão explícita desta rodada; deve ser apresentado como evolução funcional, separada da extração para testabilidade.

| ID | Regra / contrato | Critério verificável |
|---|---|---|
| RN01 | Cliente, usuário e categoria devem existir | IDs ausentes/inexistentes produzem erros e não gravam |
| RN02 | Cada lançamento deve possuir `0 < horas <= 24` | Zero/negativo/nulo/24.0001 são rejeitados; 23.75 e 24.00 são aceitos |
| RN03 | Data é obrigatória e não pode ser futura | O formulário sem data usa a data atual; o serviço rejeita data nula ou futura |
| RN04 | Fim de semana é permitido com aviso | O aviso não invalida a entrada nem impede sua gravação |
| RN05 | Valor de uma linha é horas multiplicadas pela tarifa da categoria | Cálculo do serviço em `BigDecimal`; arredondamento da exibição a duas casas |
| RN06 | Relatório mensal usa o primeiro e o último dia reais do mês | `YearMonth`; cobre fevereiro bissexto, fevereiro comum e mês de trinta dias |
| RN07 | Formatação para exibição usa o fuso padrão da aplicação | `DateTimeUtilsRegressionTest`; objetos em outros fusos não determinam o dia exibido |
| RN08 | Datas verbosas nulas geram `IllegalArgumentException`; conversões nulas mantêm `NullPointerException` | Contrato documentado e testes de exceção; o subtipo de exceção verbosa evoluiu do legado |

`step=0.25` no formulário é uma restrição da interface, não uma garantia de múltiplos de 0.25 no servidor. O banco armazena horas com escala 2. O cálculo do serviço e as JSPs de relatórios ainda diferem em sua implementação numérica; o ensaio exercita os valores controlados descritos nos resultados.

## Requisitos não funcionais e verificação

| ID | Requisito no escopo | Evidência / limite |
|---|---|---|
| RNF01 | Execução reproduzível com JDK 21, Gradle Wrapper, Derby e Open Liberty | Build, versão fixa do runtime, drivers provisionados e lançador nativo |
| RNF02 | Separação de apresentação, controle e validação no registro de horas | JSP protegida, controlador e serviços; demais páginas preservam estrutura legada |
| RNF03 | Regressão automatizada e isolamento de dados | JUnit, Derby temporário e HTTP em instâncias separadas; sem banco de desenvolvimento |
| RNF04 | Conteúdo da descrição escapado na view refatorada | `c:out` e teste HTTP com HTML; não constitui auditoria de segurança global |
| RNF05 | Gate da classe nova de preparação | Pelo menos 90% de linhas e 80% de decisões, via JaCoCo |
| RNF06 | Preservação da baseline | `main` em `8f9d3e4`; alterações entram por branch e PR contra `refactored` |

## Casos de uso simplificados

**UC01 Registrar horas:** o operador seleciona as referências, informa horas/data/descrição e envia o formulário. O controlador converte parâmetros; o serviço valida, persiste uma vez e devolve erros/avisos. A página mostra o resultado e a tabela atualizada. Fluxos alternativos: conversão inválida, referência inexistente, quantidade fora dos limites, data futura e erro de banco.

**UC02 Consultar relatório mensal:** o operador escolhe ano e mês. A página usa o mesmo provedor de conexão dos DAOs, consulta o intervalo real e apresenta totais por nome de cliente. Lançamentos do primeiro dia do mês seguinte não entram no resultado.

**UC03 Manter cadastros:** o operador cadastra clientes, funcionários ou categorias pelas páginas legadas; listagens refletem os dados persistidos. Clientes referenciados não podem ser removidos pelo banco sem tratar seus lançamentos. A tarifa de categoria é atualizável; não há histórico de tarifa por lançamento.

## Evolução proposta

Autorização por perfil, proteção contra CSRF, validação uniforme dos demais cadastros, valor histórico da tarifa, relatórios tipados e migração ampla para `java.time` são propostas. Não são apresentadas como implementações concluídas. Não foram definidos SLA ou metas de desempenho sem medição.
