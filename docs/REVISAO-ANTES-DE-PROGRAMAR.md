# Revisão antes do primeiro PR de código

**Status: revisão somente leitura do Java na base `f6f583e`.** Este roteiro não muda código, banco, dependências ou produção. Partir da ponta atual de `main` quando o trabalho começar e verificar se algum PR já resolveu o mesmo ponto.

## Primeiro PR: duas correções no agendamento público

| Problema confirmado | Mudança mínima proposta | Não mudar neste PR |
| --- | --- | --- |
| Em [AppointmentService.summary](../src/main/java/br/com/agendafacilpro/service/AppointmentService.java#L228-L241), apenas `CONFIRMED` recebe texto próprio. Um comprovante cancelado, concluído, faltou ou expirado pode dizer que está aguardando aprovação. [O template](../src/main/resources/templates/public/success.html#L28-L30) mostra status, título e próximo passo separados. | Derivar os três textos do mesmo estado persistido. Tratar expressamente os seis estados; a próxima ação deve corresponder ao estado. Manter busca por estabelecimento e token e não expor telefone do cliente no comprovante. | Não alterar transições, expiração, regras de aprovação nem layout geral. Não transformar leitura do comprovante em nova reserva. |
| Em [confirm.html](../src/main/resources/templates/public/confirm.html#L53-L65), nome e telefone já estão no formulário de confirmação, mas **Voltar e corrigir** usa um GET que não carrega esses valores. O [controlador](../src/main/java/br/com/agendafacilpro/web/PublicBookingController.java#L83-L105) aceita nome/telefone opcionais por query string; usar isso para corrigir criaria vazamento em URLs. | Testar um POST de edição separado, protegido por CSRF, a partir do formulário existente. O POST só renderiza a edição, não grava agendamento nem consome tentativas do agendamento final. Transportar os dados no corpo e manter o comportamento de campos obrigatórios e honeypot. Procurar usos dos parâmetros GET antes de removê-los. | Não gravar rascunho no banco, não pôr dados em URL, cookies, armazenamento local ou logs, não desativar CSRF nem mudar a rota final `/confirmar`. |

## Testes que precisam acompanhar

- No comprovante, testar os seis estados e a combinação entre selo, título e próximo passo. O caso que motivou a correção é **recusado/cancelado**: não pode dizer que ainda aguarda aprovação. Conferir a separação por loja e o tratamento de comprovante inexistente.
- No navegador ou em teste da rota, preencher dados fictícios, ir à revisão, tocar em **Voltar e corrigir**, conferir nome e telefone preenchidos, editar e concluir. Verificar URL e redirecionamentos sem dados pessoais, CSRF ativo e que revisão/edição não salvam registro. Testar duas abas com dados diferentes, para não misturar rascunhos.
- Se outra pessoa ocupar o horário antes de confirmar, o servidor continua recusando o conflito sem apagar os dados. Selecionar outra opção não pode persistir duas vezes.
- Reusar [PublicBookingControllerFlowTest](../src/test/java/br/com/agendafacilpro/web/PublicBookingControllerFlowTest.java), [PresentationTemplatesTest](../src/test/java/br/com/agendafacilpro/web/PresentationTemplatesTest.java) e, quando necessário, [WebErrorHandlingTest](../src/test/java/br/com/agendafacilpro/web/WebErrorHandlingTest.java). A suíte com PostgreSQL cobre concorrência e intervalos adjacentes em [AppointmentOverlapPostgresIntegrationTest](../src/test/java/br/com/agendafacilpro/service/AppointmentOverlapPostgresIntegrationTest.java). Não enfraquecer asserções existentes para liberar o PR.
- Rodar primeiro os testes afetados. Depois de integrar as duas mudanças, executar `mvn clean verify` ou usar o CI com Java e Docker para os testes de PostgreSQL. Conferir o fluxo no navegador com dados fictícios, de preferência também no celular. CI verde não comprova por si só a usabilidade.

## Como paralelizar sem retrabalho

Quando começar a programação, fixar o mesmo commit de partida e separar dois pacotes independentes:

1. **Comprovante:** serviço e testes de status. Usar teste novo focado se o teste compartilhado ficar com outra frente. Não editar formulário público.
2. **Voltar e corrigir:** controlador público, formulário, templates e testes do fluxo. Não editar o serviço de status.

Cada frente trabalha em branch ou worktree próprio. A integração revisa o diff combinado, resolve qualquer ponto compartilhado e roda a suíte completa uma vez na revisão final, além dos testes direcionados de cada frente. Não abrir um agente extra para repetir a mesma leitura. Usar execução leve para mudanças pequenas; reservar revisão mais forte para concorrência, dados de clientes, permissões e pagamentos. Conferir o uso disponível antes de iniciar novas rodadas e evitar reexecutar a mesma suíte sem mudanças.

**Depois do primeiro PR:** agenda diária no celular e confirmação de como tratar telefone compartilhado antes do piloto real; depois Copiar horários. Bot em número de teste, Pix e administração comercial têm critérios separados no [roteiro operacional](ROTEIRO-OPERACIONAL-BARBEARIA.md). Não começar todas essas frentes juntas.
