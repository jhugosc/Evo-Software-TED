# Matriz de rastreabilidade de qualidade

Responsável pela validação: João Hugo (Função 5). Os identificadores abaixo são locais à QA e permitem associação ao catálogo de requisitos do projeto.

O [catálogo de requisitos](CATALOGO_REQUISITOS.md) consolida RF01–RF14, RN01–RN08 e RNF01–RNF06. O limite de 24 horas e a manutenção do aviso de fim de semana foram confirmados pelo responsável pelo repositório em 29/11/2026.

| ID | Comportamento / critério | Código | Teste / evidência | Origem e estado |
|---|---|---|---|---|
| QA-R01 | Persistir lançamento válido uma vez | BillingService.registerBillableHour | BillingServiceTest.registersValidEntryOnce; BillingPersistenceIntegrationTest.registerPersistsOnceAndFeedsCustomerBill | Preservação; passa |
| QA-R02 | Bloquear horas zero/negativas/nulas | BillableHourValidator.validate | BillingServiceTest.rejectsZeroHours/rejectsNegativeHours/rejectsNullHours; HTTP POST hours | Correção integrada; comportamento caracterizado |
| QA-R03 | Bloquear data futura/nula | BillableHourValidator.validate | BillingServiceTest.rejectsFutureDate/rejectsNullDate; BillingPersistenceIntegrationTest.futureDateDoesNotWriteAnyRecord | Correção integrada; comportamento caracterizado |
| QA-R04 | Verificar cliente/categoria/usuário existente | BillableHourValidator.validateCustomer/validateCategory/validateUser | BillingServiceTest.rejectsMissingCustomer/rejectsMissingCategory/rejectsMissingUser; HTTP usuário inexistente | Correção já integrada; passa |
| QA-R05 | Aceitar fim de semana com aviso | BillableHourValidator.validate; HoursController.registerHours | BillingServiceTest.registersWeekendEntryWithWarning; BillingPersistenceIntegrationTest.weekendWarningDoesNotPreventPersistence; HTTP | Legado web aceita sem aviso; comportamento integrado caracterizado |
| QA-R06 | Manter precisão decimal no cálculo | BillingService.calculateLineAmount/generateCustomerBill | BillingServiceReportTest.billTotalsCustomerEntriesAcrossCategoriesAndPeriods; RecentHoursServiceTest.preparesEveryFieldAndRoundsOnlyForDisplay | Preservação e consolidação de cálculo; passa |
| QA-R07 | Filtrar mês/ano no relatório do serviço | BillingService.generateMonthlyReport | BillingServiceReportTest.monthlyReportTotalsOnlySelectedPeriodAndGroupsRevenueByCategoryName | Serviço passa; JSP fora do escopo deste teste |
| QA-R08 | Consultar por cliente/usuário, em ordem de data | BillableHourDAO.findByCustomerId/findByUserId | BillableHourDAOTest.findsOnlyHoursForCustomerInDescendingDateOrder/findsOnlyHoursForUserInDescendingDateOrder | Preservação; passa |
| QA-R09 | Gravar, consultar, alterar e excluir com Derby real | BillableHourDAO.save/findById/update/delete | BillingPersistenceIntegrationTest.saveAndFindByIdPreserveEveryAttributeAndGeneratedId/updatePersistsValuesWithoutChangingCreationTime/deleteReportsExistingAndMissingRecords | Passa |
| QA-R10 | Banco impedir referência órfã | Constraints do schema; BillableHourDAO.save | BillingPersistenceIntegrationTest.foreignKeyConstraintRejectsOrphanEvenWhenDaoIsCalledDirectly | Passa; SQLState 23503 |
| QA-R11 | Erro de escrita não indicar sucesso | BillingService.registerBillableHour; HoursController.registerHours | BillingPersistenceIntegrationTest.databaseWriteFailureIsPropagatedAndLeavesNoPartialRecord; HoursControllerTest.persistenceFailureIsLoggedWithoutExposingTechnicalDetails | Passa |
| QA-R12 | Manter as duas rotas de horas e proteger a view | HoursController @WebServlet; WEB-INF/views/hours.jsp | HoursControllerTest.preservesBothPublicRoutesAndContainerConstructor; ensaio HTTP das rotas e WEB-INF | Passa no Liberty |
| QA-R13 | Ordenar horas recentes por data/criação; limitar a 20 válidas | RecentHoursService.prepareRows | RecentHoursServiceTest.sortsByDateThenCreationTimeDescending/limitsTableToTwentyMostRecentValidEntries/skippedEntriesDoNotConsumeTheTwentyRowLimit | Preservação nesta contribuição; passa |
| QA-R14 | Usar data atual controlável quando formulário não a informa | HoursController, Supplier<LocalDate> | HoursControllerTest.missingAndBlankDateUseInjectedToday | Preservação; passa |
| QA-R15 | Não expor detalhes técnicos em mensagens da página refatorada | HoursController.registerHours/loadPageData | HoursControllerTest.persistenceFailureIsLoggedWithoutExposingTechnicalDetails/independentLoadingFailuresKeepPageRenderable | Passa no contrato do controlador |
| QA-R16 | Exibir descrição com escape HTML | WEB-INF/views/hours.jsp, c:out | HTTP escape de HTML na JSP real; integração quotedAndHtmlTextAreStoredAsDataWithoutChangingOtherRecords | Passa no fluxo priorizado |
| QA-R17 | Preservar contratos comuns de datas | DateTimeUtils | DateTimeUtilsTest: 15 testes sobre legado, integração e branch atual | Passa no recorte comum exercitado |
| QA-R18 | Cobertura mínima da classe nova | build.gradle, jacocoTestCoverageVerification | Gate de 90% linhas e 80% decisões; resultado 100% / 100% | Passa |
| QA-R19 | Limitar cada lançamento a 24 horas no servidor | RN02, RF07; BillableHourValidator | BillingServiceTest: limite exato, fração abaixo/acima; integração e HTTP | Evolução funcional confirmada; passa |
| QA-R20 | Exibir datas no fuso padrão da aplicação | RN07–RN08; DateTimeUtils | DateTimeUtilsRegressionTest: dois cruzamentos de dia e subtipo da exceção | Regressão específica da correção integrada |
| QA-R21 | Cadastros e relatórios usam o mesmo banco | RF04, RF10–RF12 | HTTP: nome/e-mail, fevereiro comum/bissexto, abril, cobrança e receita nos dois modos | Regressão do WAR real |

## Associação aos requisitos do catálogo

| Requisito | Cenários de qualidade |
|---|---|
| RF01–RF05 | Smoke das páginas; QA-R21 para cadastro de usuário; manutenção completa das outras páginas fica fora deste aceite |
| RF06–RF08 / RN01–RN04 | QA-R01–QA-R05, QA-R11, QA-R14 e QA-R19 |
| RF09 | QA-R13 |
| RF10–RF12 / RN05–RN06 | QA-R06–QA-R07 e QA-R21 |
| RF13 | QA-R12 |
| RF14 | Inicialização das instâncias HTTP isoladas com dados de exemplo |
| RN07–RN08 | QA-R17 e QA-R20 |
| RNF01–RNF06 | Build, QA-R08–QA-R12, QA-R15–QA-R18, ensaio HTTP e preservação do hash da baseline |

## Funcionalidades validadas somente por smoke

Dashboard, listagem de clientes, usuários, categorias e página inicial dos relatórios retornaram HTTP 200 com dados. Cadastro/exclusão/alteração completa dessas áreas não integra um aceite funcional completo.

A matriz explicita os limites do aceite: a aprovação do relatório mensal do **serviço** não implica aprovação da JSP `reports.jsp`, que ainda executa suas próprias consultas e cálculos.
