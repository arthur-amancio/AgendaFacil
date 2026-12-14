# AgendaFácil Pro: roteiro integrado para barbearias

**Status: plano de produto e de operação, não funcionalidades novas entregues.** A base já tem site sem conta de cliente, painel protegido, agenda e agendamento manual. O fluxo abaixo consolida o [piloto](PILOTO-BARBEARIA.md) e o [plano de WhatsApp e gestão](WHATSAPP-E-PLANOS.md). Em caso de dúvida sobre a ordem de entrega ou comportamento pretendido, começar por este roteiro.

## 1. Uma agenda, até três formas de marcar

| Canal | O que acontece |
| --- | --- |
| Site público, se a loja habilitar | Cliente escolhe serviço, data e horário, informa quem será atendido e o contato, confere o resumo e envia sem criar conta. Se só houver um profissional apto, não exigir uma tela só para escolhê-lo. |
| WhatsApp, quando o bot estiver pronto | Bot aceita botão ou resposta numérica, confirma data e serviço e mostra opções reais. Repete profissional, horário e nome antes de enviar. Oferece atendimento humano a qualquer momento; enquanto uma pessoa assume, o bot não disputa a conversa. |
| Painel privado | O barbeiro lança pedidos do telefone, balcão ou WhatsApp diretamente na mesma agenda; o cliente não é obrigado a usar o site nem o bot. “Copiar horários” só compartilha opções, não reserva. |

O dono pode usar o modo WhatsApp e painel privado sem abrir agenda pública. Se desligar o site, bloquear **novas reservas** por esse canal também no servidor, preservando os comprovantes antigos. O plano com bot pressupõe que exista alternativa humana. Se o WhatsApp falhar e o site estiver desligado, continuar agendando manualmente pelo painel a partir de telefone ou balcão; não ligar o site sem decisão do dono.

## 2. Fluxo do atendimento, do primeiro contato à saída

1. **Configurar a agenda:** horários, pausas, bloqueios, serviços com duração e preço e profissionais habilitados; testar tudo com dados fictícios e conferir o fuso no celular.
2. **Oferecer horários:** site, bot e painel consultam o mesmo cálculo de disponibilidade. Verificar a duração inteira, não só a hora inicial. Na agenda pública exibir apenas opções disponíveis, nunca nome ou contato de outra pessoa. Uma oferta, revisão ou mensagem copiada não segura a vaga.
3. **Salvar uma única vez:** vincular loja, profissional, serviço, horário, pessoa atendida e contato. Ao salvar, revalidar o intervalo inteiro e manter a restrição de sobreposição no PostgreSQL. Se outra pessoa já pegou a vaga, preservar os dados já informados e oferecer alternativas. Tratar a repetição da última confirmação sem criar outro agendamento.
4. **Mostrar o resultado real:** solicitação válida pode ficar pendente de aprovação ou confirmada conforme as regras públicas; a marcação manual autorizada entra confirmada. Pendência válida e confirmação ocupam a vaga. Na aprovação, manter o controle sobre estado expirado ou cancelado. Recusa e expiração liberam o intervalo e atualizam o comprovante. Cada canal deve informar o desfecho; se não der para avisar pelo bot, deixar tarefa humana.
5. **Receber, sem confundir com atendimento:** registrar dinheiro, Pix ou cartão manualmente no painel. Quando o Pix opcional estiver disponível, oferecer **Pagar agora por Pix** ou **Pagar na barbearia** somente após confirmar o horário. O provedor deposita o valor na conta da barbearia. O Pix venceu sem pagamento? A reserva confirmada continua válida, com pagamento no local.
6. **Concluir ou tratar exceção:** Ronaldo pode concluir, registrar falta ou cancelar. Se remarcar, validar e trocar o horário numa única operação: se o novo falhar, manter o anterior. Recebimento não é desfeito automaticamente só porque o atendimento mudou. Se houver pagamento e cancelamento, mostrar pendência de reembolso, sem apagar o histórico e sem presumir que o dinheiro já voltou.

### Três estados que não podem virar um só

| O que está sendo acompanhado | Exemplos |
| --- | --- |
| **Atendimento** | Pendente, confirmado, concluído, cancelado, falta, expirado. Decide o que ocupa a agenda. |
| **Recebimento do corte** | Aberto, recebido, estorno a tratar, estornado. Decide o que entra no controle financeiro; o meio pode ser manual ou Pix integrado. Não decide sozinho se o horário existe. |
| **Plano da barbearia** | Em teste, ativo, em carência por atraso, suspenso ou encerrado. Decide acesso a recursos, não altera o estado dos cortes. A situação do bot (ligado/desligado/com falha) é separada. |

## 3. O que cada pessoa precisa enxergar

- **Barbeiro:** abrir na **Agenda de hoje**, com todos os horários e próximo atendimento. Ver por dia e tocar para abrir detalhes; voltar para o mesmo dia. Mostrar situação escrita e origem (Site, WhatsApp ou Manual). Botões grandes, sem depender só de cor. Telefone só nos detalhes. Para família com um número só, registrar separadamente quem é atendido e quem é o contato. Exibir recebimentos do dia por data de pagamento, não pelo dia do corte; mostrar o que falta receber à parte.
- **Dono da loja:** ver agenda e serviços da sua barbearia, decidir quais canais usar, ver mensagens que precisam de ajuda, conexão do WhatsApp, cota e falhas, sem precisar consultar outro painel para confirmar o horário. Nas primeiras versões, não é necessário reproduzir toda a caixa de mensagens.
- **Administrador da plataforma:** gerenciar lojas, planos, períodos de teste, permissões, cota e falhas. Conta individual com autenticação reforçada, ações auditadas. Sem acesso padrão a contatos e conversas. Um usuário da loja não pode abrir registros da outra, nem passando outro identificador ao servidor.

## 4. Regras para evitar erros na prática

| Se acontecer… | O sistema deve… |
| --- | --- |
| Site e bot tentam reservar o mesmo intervalo, ou chega uma confirmação repetida | Gravar apenas uma reserva conflitante; a outra vê alternativas. Repetição da mesma tentativa devolve o resultado já salvo. Testar também manual contra site, serviços de durações diferentes e horários exatamente adjacentes. |
| Chega evento duplicado, fora de ordem ou de origem desconhecida | Validar origem, resolver a loja no servidor e não repetir reserva, envio ou recebimento. Usar regras de limite por loja e remetente para o bot, sem contar o IP do provedor como se fosse do cliente. |
| Reserva está salva, mas a mensagem falhou | Manter a reserva e mostrar aviso no painel. Antes de reenviar, conferir se ainda corresponde ao estado atual; nunca confirmar um horário que já foi cancelado. |
| Alguém diz que pagou, o Pix venceu ou o aviso chega atrasado | Não confiar em print. Confirmar cobrança pela API, conferindo ID, conta, valor e estado. Não lançar duas vezes nem reativar reserva cancelada; abrir tarefa de conferência/reembolso se necessário. |
| Lojista lançou pagamento manual e também chegou baixa do Pix | Não contar os dois por padrão. Mostrar divergência, preservar os dois registros de origem e permitir acerto auditado. Se houve dois pagamentos reais, tratar o excedente, não escondê-lo. |
| Fatura da loja venceu ou o bot atingiu uma cota | Atraso usa carência combinada antes de suspender novas reservas em todos os canais. Cota do WhatsApp pausa só a automação; agenda e atendimento humano continuam. Não apagar reservas antigas ou ofertas já liquidadas. |
| Falha no banco, internet ou integração | Não prometer “reservado” antes de gravar. Se só uma integração falhou, usar painel e canal alternativo. Se o painel também ficar indisponível, combinar atendimento provisório e conferir na agenda antes de confirmar aos clientes. |
| O plano muda durante uma conversa | Invalidar ofertas não salvas afetadas pela mudança; preservar reservas e fila humana. Reativar de forma explícita, sem ressuscitar ofertas antigas. |

## 5. Primeiro piloto: um mês grátis, sem conversão automática

- O período começa na **data acordada de início de uso real**, não no dia em que a conta técnica for criada. Registrar início, fim e escopo antes do aceite. Não apresentar isso como trinta dias de tolerância para mensalidade vencida.
- O piloto gratuito inclui site opcional, painel e agendamento manual, com **Copiar horários** quando estiver validado. Bot oficial e Pix integrado não são promessa do primeiro mês: só ativar depois dos testes e de confirmar custos e escopo com o dono. O controle manual de recebimentos pode entrar antes, se aprovado.
- No início: configurar agenda, serviços e bloqueios; testar uma marcação pelo site (se habilitado), uma manual, um cancelamento e um recebimento manual quando disponível. Durante uma semana típica, medir tempo para responder, número de marcações resolvidas sem ajuda e pedidos repetidos que o bot poderia tirar das costas do barbeiro.
- Antes do fim, mostrar o que está funcionando e combinar se a loja quer assinar. **Sem aceite, não cobrar nem gerar dívida.** Se o teste acabar sem renovação, bloquear novas reservas no plano de saída combinado, preservando o acesso restrito aos atendimentos já marcados. Não apagar dados automaticamente.
- Depois de uma assinatura aceita, atraso é outro fluxo: aviso, carência combinada, suspensão de novas reservas, painel restrito e reativação após pagamento confirmado. Cobrança da assinatura não se mistura com o Pix dos cortes.

## 6. Ordem de entrega e critérios para liberar

O [checklist do primeiro PR](REVISAO-ANTES-DE-PROGRAMAR.md) lista os arquivos, testes e divisão do trabalho antes de alterar o Java.

1. **Base antes do piloto:** corrigir comprovante, retorno de formulário e telefone compartilhado; abrir a agenda no dia selecionado sem cortar após seis; testar cadastro manual, horários/pausas, concorrência e acesso ao painel.
2. **Piloto de um mês:** começar depois de um ensaio com dados fictícios. Observar se o barbeiro, sem instruções, acha o próximo atendimento, oferece opções e registra um cliente de fora do site. Medir se o uso justifica automatizar o WhatsApp.
3. **Bot em ambiente de teste:** testar duas barbearias isoladas, fila humana, eventos repetidos, aviso atrasado, mensagens fora da janela, cota, troca de plano e perda de conexão. Só usar número real com autorização do dono, compatibilidade conferida e plano de retorno à marcação manual.
4. **Pix opcional em ambiente de teste:** validar cobrança por atendimento, valor/conta errados, aviso repetido ou perdido, pagamento após cancelamento, divergência com baixa manual e estorno. Só usar dinheiro real com conta comercial e escopo aprovados.
5. **Comercial:** começar com dois planos (Agenda e Agenda + WhatsApp), validar custo por loja e volume de mensagens antes de publicar preços. Adiar cobrança automatizada e painel global completo até validar o uso, mas testar isolamento e acesso administrativo mínimo desde a primeira integração.

**Critério de parada:** se houver duplicidade de horário, confirmação falsa, recebimento incorreto ou exposição de dados de outra loja, desabilitar o fluxo afetado, preservar registros e voltar à alternativa manual segura. Corrigir e repetir o cenário com dados fictícios antes de reativar. Os testes acima são critérios de entrega, não resultados já executados.
