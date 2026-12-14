# WhatsApp, agenda unificada e planos por barbearia

**Status: proposta para depois do piloto inicial.** Não há bot conectado nesta entrega. Mantemos o [piloto simples](PILOTO-BARBEARIA.md) como primeira etapa e a agenda atual como fonte oficial dos agendamentos.

## Decisão: WhatsApp e site, sem separar as agendas

- **Cliente:** pode marcar pelo site sem conta, conversar pelo WhatsApp sem abrir o site, ou pedir ao barbeiro para lançar o horário por ele.
- **Barbeiro:** usa o painel existente no celular. A agenda mostra todos os atendimentos e identifica a origem: Site, WhatsApp ou Manual. Uma seção pequena de WhatsApp mostra conexão, atendimentos que pediram ajuda e falhas de envio. Não reconstruir um WhatsApp inteiro no painel.
- **Administrador da plataforma:** tem um painel separado para gerenciar todas as barbearias, planos e estado das integrações. Cada barbearia mantém acesso apenas à própria agenda e aos próprios clientes.

## Opção por loja: WhatsApp para o cliente, painel privado para a equipe

O site público continua disponível como opção da plataforma, mas cada loja pode escolher não oferecer novas reservas pelo site. No modo WhatsApp, a pessoa marca pelo bot ou fala com o barbeiro, que pode lançar por ela. Não criar uma segunda agenda nem tratar o painel privado como parte do site público.

- **Agenda de hoje:** horário, nome, serviço, situação do atendimento e origem. Abrir detalhes ao tocar, com atalho para agendar manualmente, bloquear um horário e assumir pedidos de ajuda. Filtrar por dia e, quando houver equipe, por profissional.
- **Recebimentos de cortes:** começar com controle manual: valor cobrado, quanto foi recebido, meio de pagamento e opção de corrigir o lançamento. Mostrar total recebido no dia e valores ainda em aberto, sem contar um atendimento cancelado como receita nova nem apagar um recebimento já registrado. “Atendimento concluído” e “Pagamento recebido” são estados distintos; guardar a data do recebimento e distinguir o total em dinheiro do Pix/cartão sem fazer conciliação automática.
- **Sem pagamento pelo bot no piloto:** não coletar dados de cartão nem validar comprovante por chat. O cliente paga como já paga hoje. A mensalidade devida pela barbearia à plataforma continua separada dos recebimentos de cortes.
- **Continuar funcionando se o bot cair:** disponibilizar telefone/atendimento humano e lançamento manual. O dono escolhe se quer ativar o site como alternativa, sem ligar silenciosamente. Quando novas reservas pelo site estiverem desligadas, bloquear também o envio direto no servidor, mas preservar comprovantes e reservas já criadas.
- **Plano e teste:** encaixar o modo em Agenda + WhatsApp, sem cobrar por um link público que a loja não usa nem criar tabela nova só por esconder o link. Antes de ativar o bot real, testar agenda no celular, recebimento manual, indisponibilidade do bot e a configuração de canal com dados fictícios.

## Evolução opcional: cliente pode deixar o corte pago

Depois de o agendamento estar **confirmado**, oferecer **Pagar agora por Pix** ou **Pagar na barbearia**. Se a reserva ainda depende de aprovação, não criar uma cobrança. Expirar o QR sem pagamento não cancela uma reserva confirmada. Pagamento antecipado opcional não é sinal obrigatório para segurar vaga; não misturar os fluxos.

- Gerar uma cobrança por atendimento, na conta comercial configurada pela própria barbearia. Associar o ID da cobrança, estabelecimento, atendimento, valor e situação. Mostrar QR e Pix copia e cola ou link de checkout; não coletar dados de cartão nem depender de foto de comprovante.
- Receber a notificação do provedor, validar autenticidade, confirmar o estado da cobrança na API e conferir conta, valor e vínculo antes de dar baixa. Um evento repetido não pode duplicar o recebimento. Se a notificação se perder, consultar novamente o provedor sem criar nova cobrança.
- No painel, separar **pagamento recebido** de **atendimento concluído** e registrar data, valor e meio. Impedir uma segunda baixa casual quando o corte já está pago. Pagamentos por fora continuam manuais; não tentar deduzir o vínculo de um Pix avulso pelo valor.
- Se o cliente pagar depois do cancelamento, não ressuscitar a reserva. Sinalizar no painel para tratar reembolso conforme a política informada antes de pagar. Registrar estornos sem apagar o histórico. Em falha do provedor, a opção de pagar na barbearia e a agenda continuam disponíveis.
- Antes de liberar: testar confirmação, pagamento repetido e atrasado, estorno, janela de indisponibilidade, tentativa de baixa duplicada no painel e pagamento de outra loja. Escolher provedor, custos e condições de reembolso antes de usar dinheiro real. Não faz parte da cobrança da mensalidade da loja.

## Primeira conversa do bot

1. Cliente escreve “Tem corte amanhã?”. O bot oferece **Agendar** ou **Falar com a barbearia**; aceita toque ou resposta numérica. Se a intenção ou a data estiver ambígua, faz uma pergunta curta em vez de inferir.
2. Identifica serviço e data, repetindo dia da semana e data de calendário para conferir. Se só houver um profissional elegível, usa esse profissional e mostra seu nome no resumo. Oferece até três horários que comportem o serviço inteiro.
3. O cliente escolhe uma opção. O bot confirma **quem será atendido** e usa o número da conversa como contato; não pressupõe que o dono do número é quem vai cortar. Antes de gravar, mostra serviço, profissional, data e horário, com as opções **Confirmar** e **Trocar**.
4. Ao confirmar, chama a mesma operação de agendamento usada pelo site, respeitando as regras públicas. Informa o resultado real: confirmado, aguardando aprovação ou horário ocupado. Se ficou ocupado, oferece alternativas sem pedir de novo os dados já válidos.
5. Em qualquer etapa, “falar com alguém” coloca o atendimento na fila da barbearia e pausa o bot naquela conversa. Informa que uma pessoa vai responder quando puder, sem prometer resposta imediata. O barbeiro retoma o bot explicitamente quando fizer sentido. No piloto, áudio e pedidos fora do fluxo vão para atendimento humano.

Começar com um fluxo guiado em Java. IA não é necessária para lançar o piloto. Se vier depois, pode ajudar a interpretar a frase; nunca decide disponibilidade ou grava um horário sem validação e confirmação explícita.

### Exemplo de conversa

- **Saudação sem pedido:** “Opa! Aqui é o atendimento da barbearia 💈 Quer marcar um horário ou falar com alguém da equipe? 1. Ver horários e marcar. 2. Falar com a barbearia.” Aceitar botão ou número. Se a abertura já for “Tem corte amanhã?”, ir direto às opções depois de confirmar serviço, data e profissional quando necessário.
- **Opção 1:** mostrar até três horários, perguntar quem vai cortar e mostrar resumo com **Confirmar** ou **Trocar horário**. Se estiver pendente, dizer que aguarda aprovação; se confirmado, informar a data e o horário. Se a vaga não estiver mais livre, mostrar outras sem pedir o nome novamente.
- **Opção 2:** “Beleza! Vou deixar sua mensagem pra equipe. Pode escrever aqui o que você precisa, que a gente responde assim que puder.” Abrir a fila no painel como **Aguardando atendimento**, sem prometer um horário de resposta. Quando alguém assumir, manter o bot pausado até encerramento ou retomada explícita.

## Pontos críticos e soluções

| Risco | Como resolver |
| --- | --- |
| Duas pessoas escolhem a mesma vaga | Consultar a disponibilidade do servidor e revalidar o intervalo inteiro ao gravar; manter a garantia de não sobreposição do PostgreSQL. A oferta não segura vaga; uma solicitação pendente válida já ocupa o intervalo. |
| Cliente toca em uma opção antiga ou WhatsApp reenvia um evento | Vincular cada opção à barbearia, conversa e sessão, com validade curta. Processar cada ID de mensagem uma vez e cada confirmação de sessão uma vez, inclusive em tentativas simultâneas. Uma repetição deve devolver o resultado já salvo, não criar outra reserva. |
| A visita foi salva, mas a resposta não chegou | Separar estado do agendamento de entrega da mensagem. Registrar agendamento e tarefa de notificação na mesma transação; tentar entregar depois e registrar falha separadamente. Em caso de resposta incerta do provedor, não prometer entrega sem duplicatas. Nunca recriar a reserva só para reenviar. |
| Cliente fala com o bot enquanto o barbeiro tenta responder | Fila com indicação de quem assumiu e pausa por conversa. Se a barbearia usar o aplicativo no mesmo número, testar a compatibilidade do atendimento manual e o comportamento da integração antes de anunciar essa opção. |
| Número desconectado, cota atingida ou WhatsApp fora do ar | Deixar site e agenda manual funcionando. Mostrar no painel por que a automação parou e onde o barbeiro pode agir. O link do site continua divulgado separadamente; não depender de enviar um aviso por um canal indisponível. |
| Mensagens de uma loja aparecem na outra | Associar cada número comercial da API a uma única barbearia, validar a assinatura dos eventos e resolver a barbearia no servidor antes de acessar dados. Isolar sessão, fila e permissões por estabelecimento; não confiar em identificadores enviados pelo cliente. |
| Gastos ou mensagens que ninguém esperava | Usar a API oficial, começar com conversas iniciadas pelo cliente e sem campanhas. Controlar uso, limite e custos por barbearia. Não assumir que respostas dentro da janela são gratuitas: conferir franquia, tarifas do Brasil, forma de pagamento da conta e eventual taxa do provedor antes do piloto. Fora da janela de 24 horas, mensagens proativas precisam de modelo aprovado aplicável; confirmar condições de contato e preço antes de habilitar lembretes. |
| Exposição de clientes | Mostrar no painel só o necessário para atendimento, restringir acesso por papel e estabelecimento, evitar telefone e conteúdo de conversa nos logs, definir retenção e proteger credenciais fora do Git. Não importar histórico antigo por padrão. |

## Administração e planos

Hoje o sistema isola estabelecimentos e tem papéis `OWNER` e `STAFF`; o cadastro inicial tem um procedimento operacional. O papel **Administrador da plataforma** e a gestão de planos são novos. Não transformar `OWNER` em acesso global.

| Papel | Acesso proposto |
| --- | --- |
| Administrador da plataforma | Cadastrar, ativar ou pausar barbearias; gerenciar planos e exceções com prazo; ver conexão, consumo agregado e falhas da integração. Sem acesso padrão a conversas ou dados de clientes. |
| Dono da barbearia | Ver e gerenciar a própria agenda, equipe e configuração do WhatsApp; acompanhar uso e seu plano. |
| Equipe | Ver e operar apenas a agenda da própria barbearia, conforme permissões; definir antes do piloto em equipe se cada profissional vê só a própria agenda. |

Começar com dois planos, sem preços publicados: **Agenda** (site público, painel e marcação manual) e **Agenda + WhatsApp** (bot oficial, fila humana e cota configurável). Separar plano contratado, situação da barbearia, estado do número e uso. Verificar permissões e recursos no servidor, não só na interface. Definir claramente o que conta na cota, o período, o fuso e a diferença entre limite do produto e cobrança do provedor. Adiar cobrança automática.

O administrador usa conta individual com autenticação reforçada. Mudanças de plano, cota, status ou integração devem registrar autor, data, motivo e valores anterior e novo. Se o plano perder WhatsApp, não apagar reservas nem desativar o site: desligar só a automação e explicar o motivo no painel. Se for necessário acesso excepcional de suporte a dados, tratar separadamente com autorização, prazo e auditoria.

## Como validar o preço no piloto

- Cobrar mensalidade por barbearia, não por cliente ou agendamento. Testar primeiro com uma loja e um profissional, sem taxa de instalação ou cobrança automática. Só começar a cobrar após o teste e com aceite explícito do dono.
- O plano Agenda tem preço fixo; WhatsApp é um adicional. Antes de oferecer o bot, medir respostas enviadas, custo do provedor e tempo de suporte. O piso por loja precisa cobrir infraestrutura rateada, suporte, custo de cobrança e consumo de mensagens.
- Não anunciar mensagens ilimitadas. Separar a cota comercial do produto da franquia do provedor; mensagens de serviço e modelos podem ter preços diferentes. Medir mensagens enviadas para prever a cota do produto e entregues/classificadas para conferir custos. Alertar antes de atingir a cota e, no piloto, passar para atendimento manual sem cobrança surpresa. A agenda e o site continuam operando.
- Não publicar valores definitivos antes de validar aceitação e custo real com a primeira loja.

## Falta de pagamento: suspender novas reservas, preservar as existentes

- **Em dia:** a loja usa os recursos do plano. **Em atraso:** avisar o dono no painel, mostrar o vencimento, o saldo em aberto e como regularizar. Dar um prazo de carência claro, definido antes de contratar (por exemplo, sete dias corridos no piloto). Não suspender por falha de integração ou pagamento ainda em análise.
- **Suspensa por inadimplência:** bloquear novos agendamentos pelo site, pelo bot e pela criação manual do painel, com a regra aplicada no servidor. Desativar ofertas do bot ainda não confirmadas. O público vê um aviso neutro de que novas reservas estão indisponíveis e pode ver o contato comercial autorizado; não vê dívida nem motivo de cobrança.
- **Painel restrito:** manter acesso da própria loja aos agendamentos já registrados e permitir cancelamentos, consultas para atender os clientes e regularização. Não apagar dados, cancelar reservas em massa nem esconder agendamentos. O acabamento do piloto deve separar esses acessos das telas que criam novas reservas.
- **Reativação:** liberar o plano quando o pagamento for confirmado. Enquanto a cobrança for manual, o administrador registra o recebimento, motivo, data e responsável. Se houver integração depois, usar o estado confirmado do provedor, deduplicar eventos e nunca reativar com base apenas no comprovante enviado. Não reativar ofertas antigas nem repetir mensagens.
- **Controles:** separar situação financeira, estado operacional da loja e conexão do WhatsApp. A suspensão de uma loja não afeta outras. Testar vencimento, carência, suspensão com reserva futura, pagamento em análise, reativação e tentativa de contornar a regra por outro canal, tudo com dados fictícios.

## Entrega em etapas e testes

1. **Base:** corrigir comprovante, telefone compartilhado e experiência da agenda no celular. Manter agendamento manual e “Copiar horários”. Testar com dados fictícios.
2. **Bot de teste:** usar Cloud API oficial com número de teste. Testar site contra bot no mesmo horário, evento repetido, oferta vencida, cliente pendente, falha de envio após salvamento e transferência humana.
3. **Antes de conectar um número real:** testar com duas barbearias fictícias, permissões, mudança de plano, limite atingido e desligamento do bot sem afetar a agenda. Checar a elegibilidade do número comercial atual para coexistência com o WhatsApp Business. Não migrar o número sem aprovação do dono e plano de retorno.
4. **Piloto:** uma barbearia, sem disparos ou cobrança automática. Medir marcações concluídas sem ajuda, transferências humanas, falhas de entrega e conflitos evitados. Se houver reserva duplicada, vazamento entre lojas ou confirmação falsa, desligar o bot e manter site e agenda manual.

## Parecer de revisão: o que valida o investimento

A revisão com GPT-6.3 Astra manteve a recomendação de WhatsApp e site, mas não recomendou lançar bot e painel comercial juntos. Observar primeiro uma semana típica com agenda móvel, lançamento manual e cópia de horários. Contar quantos pedidos o barbeiro resolve, quanto tempo leva e quantos exigem nova conversa. Só levar o bot a um número real se houver trabalho repetitivo a reduzir. Ter isolamento e controle mínimo do plano desde o primeiro teste com duas lojas; adiar o painel global completo e a cobrança até validar o uso.

- **Origem e limites:** reutilizar as regras de reserva, não o controlador do site. O IP do webhook não identifica o cliente; se ele entrar na cota pública, mensagens de clientes diferentes podem compartilhar o mesmo limite. Preservar a proteção do site e contabilizar o bot por barbearia e remetente verificado, após deduplicar o evento. Registrar origem explicitamente: atendimento lançado pelo barbeiro por causa de uma conversa é Manual; só o horário gravado pelo bot é WhatsApp.
- **Desfecho de pendências:** não parar em “aguardando aprovação”. Ao aprovar, recusar ou expirar, notificar o cliente se as regras do canal permitirem, ou criar tarefa no painel com um responsável. Revalidar o estado atual antes de enviar uma mensagem atrasada. Testar aprovação seguida de falha no envio e cancelamento: não reenviar uma confirmação que deixou de valer.
- **Mudança de plano no meio da conversa:** ao desativar a automação, invalidar ofertas ainda não gravadas e preservar reservas e tarefas humanas. Checar permissões também antes de enviar respostas atrasadas. Definir a unidade da cota antes de cobrar e impedir dupla contagem nas retentativas. Testar duas tentativas simultâneas na última unidade, redução de plano e reativação sem ressuscitar ofertas antigas.

## Referências oficiais

- [Meta: WhatsApp Business Platform e Cloud API](https://developers.facebook.com/documentation/business-messaging/whatsapp/overview/)
- [Meta: Webhooks do WhatsApp](https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/overview/)
- [Meta: Envio de mensagens](https://developers.facebook.com/documentation/business-messaging/whatsapp/messages/send-messages/)
- [WhatsApp: Política de mensagens comerciais](https://business.whatsapp.com/policy)
- [Meta: Preços e janela de atendimento](https://developers.facebook.com/documentation/business-messaging/whatsapp/pricing/)
