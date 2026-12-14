# AgendaFácil Pro para barbearias

**Status: proposta de piloto.** A ideia é usar a base do AgendaFácil Pro para substituir a agenda de papel sem obrigar quem já marca por telefone, WhatsApp ou no balcão a usar o site. Este documento não anuncia funcionalidades novas como prontas.

## O que já existe

- Página pública para escolher serviço, profissional e horário e solicitar o agendamento sem conta.
- Painel autenticado com agenda, filtro por data e formulário de agendamento manual. O profissional pode lançar o atendimento para um cliente sem conta.
- Agendamentos públicos e manuais passam pelas regras de disponibilidade do sistema. Confirmação e pendência de aprovação ocupam o intervalo; a tela de revisão não ocupa. No teste local anterior com dados fictícios, um horário já solicitado não pôde ser reservado de novo. Isso não substitui o teste de concorrência entre os dois canais.

## Como deve ficar para o barbeiro

1. **Agenda de hoje:** abrir logo após o login, com todos os atendimentos do dia em ordem de horário. Mostrar hora, nome, serviço e situação por escrito. Deixar dia anterior/próximo, **Hoje** e escolha de data à mão; semana e mês ficam como formas de navegar, não na frente da lista.
2. **Detalhe ao tocar:** mostrar o agendamento, horário, serviço, situação e contato. Telefone fora da lista principal e nunca na agenda pública. Ao voltar, manter a data selecionada.
3. **Novo agendamento:** ir direto ao formulário existente, com data e, se houver, horário preenchidos ao tocar em um horário livre. Escolher serviço, informar quem será atendido e o contato, salvar e voltar ao mesmo dia. O atendimento não exige conta de cliente. Nos fluxos atuais, reutilizar o mesmo telefone pode alterar o nome do cadastro. Antes do piloto, separar o nome de quem será atendido do telefone de contato sem reescrever o histórico.
4. **Bloquear horário:** destacar o atalho para pausas e compromissos, sem remover silenciosamente atendimentos que já existem.
5. **Copiar horários:** escolher data e serviço e marcar até três opções livres. Usar a disponibilidade do servidor para o profissional, considerando a duração completa, expediente, almoço, bloqueios e reservas. Copiar uma frase que o barbeiro cola e envia pessoalmente no WhatsApp. Se não houver opções, mostrar que o dia está sem horários em vez de copiar uma lista antiga. Se a cópia falhar, deixar o texto selecionável.

Exemplo: “Opa! Na sexta (18/12), tenho 9h30, 11h e 15h pra corte. Qual desses fica melhor? Me fala que eu confirmo por aqui.”

A mensagem **não segura os horários** nem contém dados de outros clientes. Quando o cliente responder, o barbeiro salva o atendimento manualmente. No site, o envio final grava a solicitação como confirmada ou pendente, conforme as regras; uma pendência válida já ocupa o intervalo. O servidor confere a disponibilidade de novo ao gravar; se alguém pegou o horário, a tela ajuda a escolher outro. O site deve distinguir solicitação pendente de confirmação, atendimento confirmado e cancelamento.

## Antes do piloto

1. Corrigir o comprovante que combina o status “Cancelado” com texto de espera por confirmação. Fazer o comprovante orientar corretamente em todos os estados, inclusive pendência expirada. Preservar nome e telefone ao tocar em “Voltar e corrigir”, sem pôr esses dados na URL.
2. Reduzir os toques para ver a agenda completa do dia e lançar um horário manual. No fluxo público, quando houver só um profissional apto e ativo, evitar a tela extra de seleção, mas mostrar quem vai atender antes de enviar.
3. Adicionar **Copiar horários** reaproveitando as regras existentes de disponibilidade. Sem automação do WhatsApp, Pix, fidelidade, sincronização externa de calendário ou painel de métricas no primeiro piloto.

A [proposta de WhatsApp e gestão de planos](WHATSAPP-E-PLANOS.md) é uma etapa posterior. O piloto inicial não depende da automação.

## Como saber se ficou bom

- Em um celular, achar o próximo atendimento, abrir o contato e voltar para o mesmo dia sem instruções. Com sete ou mais agendamentos, nenhum some da lista.
- Lançar um cliente que veio pelo WhatsApp e confirmar que o mesmo horário deixa de ser oferecido no site. Em duas tentativas simultâneas e sobrepostas, uma manual e outra pública, não permitir que as duas ocupem o horário.
- Para um serviço de 30 minutos, não oferecer um encaixe de 20 minutos antes do almoço. Conferir bloqueios, reservas pendentes que ocupam vaga, cancelamentos e horários adjacentes.
- Copiar opções, deixar outra pessoa pegar uma delas e verificar que o sistema pede um novo horário em vez de duplicar a reserva, sem apagar os dados já digitados. Testar também a alternativa de seleção manual do texto.
- Salvar dois atendimentos para pessoas distintas com o mesmo contato, sem trocar os nomes em outros agendamentos. Conferir que visitantes não acessam os dados do painel.

Usar dados fictícios no ensaio. Reaproveitar Java/Spring Boot, Thymeleaf e PostgreSQL. Testar com o barbeiro antes de adicionar funcionalidades maiores.

## Referências para desenhar a agenda

| Referência | O que aproveitar | O que evitar no primeiro piloto |
| --- | --- | --- |
| [Fresha: visualizações](https://www.fresha.com/help-center/knowledge-base/calendar/102254-how-you-see-your-calendar) e [detalhe de atendimento](https://www.fresha.com/help-center/knowledge-base/calendar/102285-update-appointments) | Agenda por dia, toque no compromisso para abrir detalhes e acesso rápido ao restante da semana. | Painel cheio de métricas ou informações de cliente na tela inicial. |
| [FullCalendar no GitHub](https://github.com/fullcalendar/fullcalendar), [lista](https://fullcalendar.io/docs/list-view) e [grade de horários](https://fullcalendar.io/docs/timegrid-view) | Comparar lista diária vertical com grade semanal quando surgir essa necessidade. A lista pode continuar sendo a tela padrão no celular. | Não instalar por aparência. A [linha do tempo por recurso](https://fullcalendar.io/docs/timeline-view) é Premium; conferir licença e custo antes de prometer visão por cadeira. |
| [TOAST UI Calendar no GitHub](https://github.com/nhn/tui.calendar) | Alternativa em JavaScript para avaliar visualizações de dia, semana e mês. O repositório indica licença MIT. | Não adotar antes de comparar teclado, toque, suporte da versão e tamanho no celular. Não incluir atalhos que dependam de arrastar. |
| [Easy!Appointments: disponibilidade](https://github.com/alextselegidis/easyappointments/blob/main/application/libraries/Availability.php) e [Square: agendamento manual](https://squareup.com/help/us/en/article/5349-schedule-and-accept-appointments) | Referência para validar duração completa, bloqueios e agendamentos feitos pela equipe. | Não copiar PHP nem circular horários inventados pelo calendário visual. A disponibilidade sai do backend do AgendaFácil. |

### O que prototipar com a base atual

- **Cabeçalho pequeno:** data, botões anterior/próximo e Hoje. O mês só abre para escolher outro dia; semana fica fora da tela inicial.
- **Lista do dia:** horário em destaque, nome, serviço e status escrito. Um toque abre detalhes, sem expor telefone na lista. Próximo atendimento e pausas são fáceis de distinguir. Ao voltar ou salvar, manter o dia escolhido.
- **Atalhos:** novo agendamento, bloquear horário e copiar opções. Não exigir arrastar para remarcar; abrir o formulário e confirmar. Não mostrar um intervalo como “livre para corte” antes de verificar duração do serviço, expediente e bloqueios.
- **Acessibilidade:** testar no celular, com teclado e leitor de tela. Usar foco visível, texto junto de qualquer cor, controles com área confortável de toque e sem rolagem horizontal na lista diária. [WCAG 2.2: tamanho mínimo de alvo](https://www.w3.org/WAI/WCAG22/Understanding/target-size-minimum.html).
- **Teste prático:** com sete ou mais marcações e dias vazios/lotados, verificar se a pessoa encontra sem ajuda o próximo cliente, volta à mesma data e lança um horário sem conflito. Comparar biblioteca apenas se uma grade com vários barbeiros resolver uma dificuldade observada.

A primeira implementação reaproveita os templates Thymeleaf, o CSS e a lógica Java da agenda; nenhuma biblioteca nova foi escolhida ou testada no projeto nesta pesquisa.

## Outras referências

- [Fresha: visualizações da agenda](https://www.fresha.com/help-center/knowledge-base/calendar/102254-how-you-see-your-calendar)
- [Square: agendamento manual](https://squareup.com/help/us/en/article/5349-schedule-and-accept-appointments)
- [Easy!Appointments: regras de disponibilidade](https://github.com/alextselegidis/easyappointments/blob/main/application/libraries/Availability.php) como referência de comportamento e cenários, sem copiar o código.
- [MDN: Clipboard.writeText](https://developer.mozilla.org/en-US/docs/Web/API/Clipboard/writeText) para a cópia em contexto seguro, com alternativa manual.
