# Proteção da agenda contra spam de reservas

**Status:** proposta de arquitetura e operação para validação; não representa controles novos já implementados, configurações aprovadas ou garantia de segurança. Pesquisa consultada em 25/12/2026. A validação técnica e a autorização de integrações ficam em etapas distintas.

## Objetivo

Preservar a disponibilidade dos horários para clientes legítimos, inclusive idosos, pessoas sem conta no site e famílias que compartilham telefone. O risco é o esgotamento artificial da capacidade de atendimento, mesmo quando o site continua funcionando. A OWASP denomina esse tipo de ameaça *Denial of Inventory* (OAT-021). Também é preciso limitar o volume de trabalho imposto ao sistema e ao barbeiro.

Não confundir uma pessoa ter preenchido um número de telefone, uma verificação antibot ter sido concluída e a posse do contato ter sido comprovada. São evidências diferentes. Nenhuma camada isolada elimina totalmente o risco.

## Camadas recomendadas

| Medida | Benefício | Atrito e custo |
| --- | --- | --- |
| Validação no servidor, pedidos idempotentes e limites independentes | Reduz duplicação, volume indevido e consumo de recursos. | Invisível no fluxo normal; usa aplicação e banco existentes. |
| Limite agregado de pendências que ocupam agenda | Protege diretamente a capacidade de atendimento, inclusive se outros sinais forem insuficientes. | Exige calibrar a política com o barbeiro. |
| Expiração, cancelamento e revalidação ao confirmar | Devolve capacidade ao sistema, sem sobreposição de compromissos. | Comunicar claramente o estado da solicitação. |
| Controle de volume e sinais de risco | Detecta anomalias sem depender de um único dado. | Compartilhamento de IP e telefone não significa abuso. |
| Cloudflare Turnstile, modo Managed | Camada adicional contra automação, com interação quando necessária. | Plano Free disponível; dependência externa e de navegador, não verifica telefone. |
| Código de confirmação via WhatsApp oficial | Confirma acesso ao contato informado, quando necessário. | Integração e custos a avaliar; possibilidade de atraso e abuso do envio de mensagens. |
| Sinal ou pré-pagamento opcional | Desestimula faltas e reservas sem intenção de comparecimento. | Atrito financeiro, tarifas, política de cancelamento/reembolso e conciliação; não é requisito do MVP. |

### Etapa 1 — MVP sem serviço externo obrigatório

- Manter o fluxo **serviço → dia/horário → nome e telefone de contato → solicitar**; sem conta, CPF ou cartão obrigatórios.
- Validar disponibilidade e configurações do estabelecimento no servidor. Aplicar os controles independentes por contato normalizado, sessão e IP confiável, sem usar IP compartilhado como prova de identidade ou motivo único de bloqueio permanente.
- Registrar e limitar tentativas relevantes mesmo quando não resulta reserva, com janela e retenção delimitadas. Separar os limites de leitura e de criação de pedidos para proteger os recursos do serviço sem bloquear desnecessariamente a visualização de horários. Utilizar mensagens públicas neutras e conservar a possibilidade de atendimento manual.
- Usar idempotência: reenvio do mesmo pedido após interrupção de rede ou duplo toque mantém o resultado original sem duplicar reserva. A decisão de disponibilidade, limite e gravação deve preservar a consistência transacional no PostgreSQL, mesmo com pedidos concorrentes.
- Isolar dados, limites, regras e decisões por estabelecimento. Verificar a fronteira de confiança do proxy Render para não tratar cabeçalhos fornecidos pelo visitante como prova do IP de origem. A aplicação só deve aceitar o contexto de rede entregue por infraestrutura confiável e verificada.
- Manter a agenda manual independente da entrada pública: interrupção temporária dos pedidos on-line nunca deve cancelar reservas existentes ou impedir que o barbeiro registre um atendimento legítimo.

#### Proteção de capacidade

No modo protegido do piloto, **todo pedido público sem comprovação de posse do contato no contexto da reserva** deve depender de aprovação do barbeiro e estar sujeito à capacidade de pendências, inclusive quando o número informado pertence a um contato já cadastrado. A criação manual por operador autorizado fica fora da cota de solicitações públicas, mas mantém as validações de disponibilidade, permissões e auditoria. Uma vez integrada a confirmação de contato, o fluxo de maior confiança só pode aceitar a comprovação válida no contexto desta reserva; nenhum número digitado nem cadastro anterior substitui essa comprovação.

Proposta a discutir: estabelecer uma quantidade máxima de **minutos simultaneamente retidos por solicitações não verificadas/pendentes**, por profissional e dia, considerando a duração de cada serviço. O limite precisa preservar espaço para confirmados e atendimento legítimo, mesmo em dias de poucos horários. Uma fração pequena da capacidade livre anterior à inclusão de pendências (por exemplo, 20–25%) pode ser cenário de estudo do piloto, **não configuração aprovada**. O percentual, limites mínimos/máximos, janela de expiração e exceções devem ser definidos com o barbeiro, considerando capacidade real e tempo de resposta.

Quando a capacidade de pendências atingir o limite, não ocupar mais horários. Oferecer o contato manual pelo WhatsApp; se for aprovada uma fila de interesse, ela precisa ter tamanho e prazo limitados e informar que não garante a vaga. Uma solicitação sem retenção não pode ser apresentada como agendamento confirmado. A aprovação deve revalidar a disponibilidade no mesmo fluxo transacional, sem sobreposição.

Pedidos recusados, cancelados ou expirados devolvem a disponibilidade correspondente imediatamente à próxima consulta. Uma confirmação legítima nunca deve ser cancelada automaticamente por alerta de risco de terceiros.

### Etapa 2 — proteção adaptativa e verificação

**Turnstile:** a Cloudflare permite o uso independente de seu CDN, com verificações ilimitadas e até 20 widgets por conta no plano Free na data da consulta. Avaliar um widget Managed no ponto de criação do pedido, com o mínimo de interação para a maioria das pessoas. A validação no servidor é obrigatória; observar validade, reutilização e o contexto esperado de hostname/ação. Preservar os controles locais e não armazenar o token como identidade de cliente. Em testes automatizados, usar somente credenciais oficiais de teste em ambiente separado, não atalhos de validação disponíveis em produção. O serviço requer JavaScript; em caso de indisponibilidade, incompatibilidade ou dificuldade de acessibilidade, manter um caminho claro para o atendimento manual. Não fazer reserva sem a proteção exigida simplesmente porque o serviço externo falhou.

A integração requer chaves, gestão de segredos, mudança de política de privacidade, avaliação de acessibilidade e consentimento operacional antes da habilitação. Gratuidade da licença não significa ausência de custos de infraestrutura, manutenção ou suporte.

**Confirmação de contato:** considerar código de uso único (OTP) pelo WhatsApp oficial para primeiro contato ou situações que precisem de confirmação adicional, sem obrigar cadastro. Verificar posse por procedimento próprio, jamais assumir que digitar um número conhecido equivale à sua comprovação. O número pode pertencer à família inteira; o nome de quem receberá o serviço continua separado do contato. Definir expiração, limite de reenvios e verificações, armazenamento protegido do verificador de código e teto de mensagens por barbearia. Não enviar mensagens sem necessidade nem ativar tarifação antes de acordo e estimativa de custo. A API oficial oferece recursos de mensagens e modelos de autenticação; regras de preço e habilitação devem ser verificadas para a conta e o Brasil antes do piloto.

**Pagamento opcional:** se o estabelecimento decidir adotar sinal Pix ou pagamento prévio, explicitar condições ao cliente, conciliar o resultado do pagamento no servidor e prever cancelamento/reembolso. A Square oferece soluções comerciais de depósito, pré-pagamento e ausência como referência de produto, não como recomendação de fornecedor ou comprovação de disponibilidade no Brasil. Não penalizar faltas automaticamente sem política clara e aprovada.

## Experiência e controle

Exemplos de texto, sempre correspondentes ao estado persistido:

- Pedido recebido: “Seu pedido foi recebido. Aguarde a confirmação da barbearia.”
- Solicitação sem retenção: “O horário ainda não está reservado. Fale com a barbearia pelo WhatsApp.”
- Limite ou serviço temporariamente indisponível: “Não conseguimos concluir o pedido agora. Tente novamente mais tarde ou fale com a barbearia pelo WhatsApp.” Preservar os dados do formulário quando seguro, sem colocá-los em URL ou logs.
- Confirmado: “Agendamento confirmado para [dia], às [horário].”

O painel do barbeiro deve distinguir pedidos aguardando resposta, confirmados e pedidos encerrados; permitir aprovação, recusa e atendimento manual; indicar ocorrências em linguagem simples. Considerar um único controle “Pausar novos pedidos on-line” e indicadores agregados de volume anormal. O cliente continua podendo consultar a agenda conforme a política de disponibilidade. A pausa não é cancelamento de pedidos já existentes. Ações administrativas devem ser autenticadas, autorizadas por estabelecimento e auditadas.

## Dados, privacidade e operação

- Coletar somente nome do atendido, contato e dados necessários ao agendamento; não exigir CPF, geolocalização ou identificação adicional por padrão.
- Definir finalidades, base legal, acesso, prazo de retenção e exclusão dos dados; limitar os identificadores de segurança ao necessário. Dados pessoais usados em prevenção de abuso não são automaticamente anônimos. Preferir indicadores agregados e acesso restrito; não colocar nome, telefone completo, IP bruto ou códigos em logs desnecessários.
- Informar claramente o uso de serviço externo quando escolhido, inclusive sinais técnicos do navegador tratados pelo provedor. Não enviar dados do formulário ao serviço antibot como contexto desnecessário.
- Segredos fora do Git, segregação entre homologação e produção e visibilidade de dados limitada ao estabelecimento autorizado.
- Revisar queda de conversão legítima, volume de pendências, ocupação indevida, resolução manual, tempo de confirmação e custo durante o piloto. Ajustar limites com dados reais agregados, não com suposições sobre cada visitante.
- Seguir o guia da ANPD para pequenos agentes de tratamento e validar as obrigações aplicáveis com os responsáveis pelo tratamento antes da operação real. Esta proposta não substitui revisão jurídica ou de privacidade.

## Critérios de aceitação antes do piloto real

Em ambiente isolado, com horários, barbearias e contatos inteiramente fictícios:

- [ ] Pedidos concorrentes não ultrapassam a capacidade aprovada e não deslocam agendamentos confirmados.
- [ ] Recusa, cancelamento e expiração devolvem os minutos correspondentes à disponibilidade.
- [ ] Reenvio e duplo toque não criam duplicatas; tentativas relevantes continuam sujeitas aos limites consistentes.
- [ ] Pedidos públicos sem comprovação de posse do contato, inclusive de contatos já cadastrados, passam pela aprovação e pela capacidade de pendências; reservas manuais autorizadas não sofrem a cota pública nem dispensam a validação de disponibilidade.
- [ ] As regras mantêm isolamento entre estabelecimentos.
- [ ] Clientes legítimos de uma rede ou telefone compartilhado podem usar o fluxo ou atendimento manual.
- [ ] O barbeiro consegue consultar, confirmar, recusar, incluir manualmente e pausar entrada pública sem perder atendimentos.
- [ ] Pedidos não confirmados, fila sem retenção e agendamentos confirmados têm mensagens e estados inequívocos.
- [ ] Testes de rede/interrupção e acessibilidade não criam reservas sem autorização; fallback para atendimento manual.
- [ ] Se habilitado Turnstile, testar sucesso, falha, expiração, duplicação de token, indisponibilidade do provedor e ausência de chaves de teste em produção.
- [ ] Se habilitada confirmação por WhatsApp, testar validade do código, limites de envio/reenvio, contato compartilhado, custo máximo planejado e ausência de códigos em logs.
- [ ] Registrar evidência de regressão de regras e teste de usabilidade independente, sem publicar dados reais ou simulações de abuso em serviços públicos.

Antes de qualquer integração, documentar decisões do proprietário: limites e expiração, comportamento sem retenção, política de confirmação de novos contatos, opção de pausa, atendimento manual, eventual Turnstile, custos de WhatsApp e política de pagamento. Reavaliar em cada fase, sem anunciar proteção absoluta.

## Referências primárias

- [OWASP Automated Threats — OAT-021 Denial of Inventory](https://archive.owasp.org/index.php/OAT-021_Denial_of_Inventory)
- [OWASP Web Security Testing Guide — Denial of Inventory](https://wstg.owasp.org/latest/14-Business_Logic/11-Denial_of_Inventory/)
- [OWASP Bot Management and Anti-Automation Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Bot_Management_and_Anti-Automation_Cheat_Sheet.html)
- [OWASP Business Logic Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Business_Logic_Security_Cheat_Sheet.html)
- [Cloudflare Turnstile — visão geral e acessibilidade](https://developers.cloudflare.com/turnstile/)
- [Cloudflare Turnstile — planos](https://developers.cloudflare.com/turnstile/plans/)
- [Cloudflare Turnstile — validação no servidor](https://developers.cloudflare.com/turnstile/get-started/server-side-validation/)
- [Cloudflare Turnstile — testes](https://developers.cloudflare.com/turnstile/troubleshooting/testing/)
- [Cloudflare Turnstile — privacidade](https://developers.cloudflare.com/turnstile/reference/turnstile-privacy-addendum/)
- [Render — proteção de disponibilidade e infraestrutura de proxy](https://render.com/articles/how-render-handles-ddos-attacks)
- [Meta — plataforma oficial WhatsApp Business](https://developers.facebook.com/documentation/business-messaging/whatsapp/overview)
- [Meta — modelos oficiais de autenticação](https://developers.facebook.com/docs/graph-api/reference/whats-app-business-account/upsert_message_templates/)
- [Square Appointments — cancelamento e pré-pagamento (produto nos EUA)](https://squareup.com/help/us/en/article/5493-set-a-custom-cancellation-policy-with-square-appointments)
- [ANPD — guia de segurança da informação para agentes de pequeno porte](https://www.gov.br/anpd/pt-br/centrais-de-conteudo/materiais-educativos-e-publicacoes/guia-orientativo-sobre-seguranca-da-informacao-para-agentes-de-tratamento-de-pequeno-porte)
