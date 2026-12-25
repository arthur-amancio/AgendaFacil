# AgendaFácil — referências de experiência e critérios de aceite do piloto

**Data:** 24/12/2026 (horário de Brasília)  
**Base técnica de referência:** PR #28, `82bad71d3bd37e3d11938e1713ccec3ec6da377c` (`fix/piloto-bloqueio-reserva`).  
**Escopo:** proposta de UI/UX para revisão; não certifica testes, não altera regras de negócio e não autoriza publicação.

## Objetivo

Criar uma experiência agradável, legível e rápida para quem quer reservar um serviço pelo celular e para o profissional que atende clientes com ou sem acesso digital. Diferenciação pela simplicidade, consistência e resposta clara; não pelo acúmulo de efeitos. Manter Java, Spring Boot, Thymeleaf, PostgreSQL, fluxo atual sem conta de cliente e proteção de dados. Usar CSS e JavaScript pequenos, com melhoria progressiva; sem SPA, dependências pesadas ou cópia de UI/código de terceiros.

## Referências pesquisadas e decisões

| Referência | O que se pode aprender | Decisão no AgendaFácil |
|---|---|---|
| [Fresha — percurso do cliente](https://www.fresha.com/pt/help-center/knowledge-base/online-presence/102398-learn-how-clients-book-appointments-online) | Catálogo → profissional conforme disponibilidade → data e hora → conferência de serviço, preço e dados da reserva. | Reutilizar a lógica de progressão. Fresha exige conta para confirmar; aqui preservar a confirmação sem login já existente, com campos estritamente necessários. |
| [Booksy — como funciona](https://support.booksy.com/hc/pt-br/articles/16460433262098-Como-funciona-o-Booksy) e [confirmação](https://support.booksy.com/hc/pt-br/articles/16463923827986-Tenho-que-confirmar-os-hor%C3%A1rios-agendados-por-meus-clientes) | Separação da experiência de cliente e equipe; regras de confirmação configuráveis. | Separar a entrada pública e o painel; não mudar o estado ou modelo de aprovação existente. |
| [AppBarber — funcionalidades](https://appbarber.com.br/funcionalidades/) | Página do estabelecimento com horários, serviços, profissionais e agenda de gestão. | Mostrar identidade e informações essenciais da barbearia; não adicionar estoque, relatórios ou programas de fidelidade nesta fase. |
| [Square — agendamento online](https://squareup.com/help/us/en/article/5355-set-up-online-booking-with-square-appointments) e [configurações](https://squareup.com/help/us/en/article/5351-manage-your-square-appointments-account-settings) | Escolha de serviço/profissional, página de reserva ligada à agenda e possibilidade de atribuir profissional. | Preservar salto da seleção com um único profissional elegível; não implementar atribuição automática de múltiplos sem regra explícita. |
| [FullCalendar standard](https://github.com/fullcalendar/fullcalendar) — [MIT](https://github.com/fullcalendar/fullcalendar/blob/main/LICENSE.md), [releases](https://github.com/fullcalendar/fullcalendar/releases), [lista](https://fullcalendar.io/docs/list-view), [Vanilla JS](https://fullcalendar.io/docs/vanilla-js) | Calendário semanal de operação e lista diária. Projeto ativo, release 7.2.0 em dezembro de 2026. | Inspiração para visualização. Não precisa instalar; componentes premium têm licença própria. Sem drag-and-drop que altere horários. |
| [Easy!Appointments](https://github.com/alextselegidis/easyappointments) — GPL-3.0, [releases](https://github.com/alextselegidis/easyappointments/releases) | Fluxos de marcação e gestão; 1.6.1 estável em outubro de 2026. | Referência de interação apenas; não copiar código GPL/PHP para o projeto. |
| [Cal.diy](https://github.com/calcom/cal.diy) — MIT | Agendamento por etapas; o antigo endereço github.com/calcom/cal.com redireciona para esta edição comunitária, de uso pessoal/não produtivo recomendado pelo projeto. | Só inspiração de fluxo. Não incorporar a aplicação completa nem trocar stack. |
| [TOAST UI Calendar](https://github.com/nhn/tui.calendar) — MIT | O repositório informa arquivamento em 02/09/2026 e menciona coleta de estatísticas GA. | Descartado: sem manutenção ativa e telemetria desnecessária. |
| [Material Design 3 — easing e duração](https://m3.material.io/styles/motion/easing-and-duration), [MDN — prefers-reduced-motion](https://developer.mozilla.org/en-US/docs/Web/CSS/Reference/At-rules/%40media/prefers-reduced-motion), [WCAG 2.2](https://www.w3.org/TR/WCAG22/) | Movimento pequeno, responsivo, com respeito às preferências; controles operáveis e feedback perceptível. | Transições curtas de CSS (proposta 120–200 ms, não regra da fonte), sem movimento ornamental; alternativa estática. |

As plataformas comerciais são referências de padrões e não bibliotecas licenciadas para reutilização. Antes de introduzir qualquer pacote, confirmar licença do arquivo/versão, manter atribuições aplicáveis, justificar benefício e medir impacto. Não extrair marca, imagens, textos ou código proprietário. Nenhuma referência precisa ser incorporada para os objetivos abaixo.

## Frente A — experiência pública

- Catálogo enxuto: nome, duração, valor quando já configurado e ação única de escolha. Não inventar preços, indisponibilidade ou descontos.
- Indicador curto de progresso com etapas reais; manter o botão Voltar e preservar estado compatível. Selecionar serviço → profissional (pular quando só há um elegível, conforme fluxo atual) → data → horário → conferência → confirmação do servidor.
- Data explícita em pt-BR, hoje/amanhã e dias com navegação simples. Usar controles nativos ou semânticos e destacar seleção sem depender só de cor.
- Horários em grade responsiva/lista de botões com texto e estado selecionado; mostrar apenas disponibilidade calculada pelo servidor para o serviço, profissional e dia efetivos. Não inventar horários. Mudança de filtro invalida horário anterior quando necessário.
- Sem disponibilidade, explicar a situação e oferecer navegação de data. A opção **primeiro horário livre** é ideia futura caso ainda não exista, e requer consulta confiável do servidor; não inferir pelo relógio do navegador.
- Conferência resume serviço, data/hora, profissional, duração/valor quando existentes; dados de contato permanecem em POST, sem query string. Não exigir login do cliente. Confirmação aparece somente após resposta real, com o estado correto do agendamento.

## Frente B — painel do profissional

- Agenda do dia em primeiro plano no celular, em ordem de horário; filtro de data, ações de Hoje e navegação, estados de ocupação e disponibilidade claramente identificados.
- A agenda semanal pode complementar no desktop se melhorar a leitura, sem duplicar ações ou ser obrigatória. Sem drag-and-drop, novas regras de reagendamento ou mutação automática.
- Permitir inclusão manual pelo fluxo já existente e acesso explícito às operações de bloquear e copiar horários. Para bloqueios, conservar intervalo, profissional e confirmação/política do servidor. Se falhar, informar e manter os campos, sem afirmar que bloqueou.
- Copiar horários é sugestão de texto, não reserva. Copiar somente horários atuais retornados pelo servidor, com data explícita; preservar recorte de serviço/profissional, invalidar opções antigas e oferecer cópia manual se clipboard indisponível. Não enviar mensagem automaticamente.
- Dados de contato acessíveis apenas no detalhe autorizado; evitar telefone/PII na listagem diária não necessária e em URLs, mensagens de erro, logs ou capturas públicas. Não revelar clientes de outros estabelecimentos.

## Frente C — identidade, movimento e feedback

Usar hierarquia visual clara, contraste legível, botões consistentes, foco visível, respiro, tipografia e paleta coerente. Cada tela deve sugerir uma próxima ação sem esconder opções essenciais. Animações discretas de opacity/transform ou mudança de cor, sem deslocamentos necessários ao uso; sem animações que retardem a interação. Usar @media (prefers-reduced-motion: reduce) para retirar ou reduzir efeitos não essenciais; manter feedback textual e foco. Se usar barra fixa inferior, não obscurecer alvo focado ou conteúdo.

No envio de um formulário, indicar processamento de forma perceptível e reduzir duplo clique; não confundir isso com proteção de concorrência. Nunca simular confirmação, bloquear a interface indefinidamente, ou repetir automaticamente uma mutação após resposta perdida. Em rede lenta, erro ou conflito, informar resultado conhecido (ou indeterminado) e como conferir/retomar; manter os dados permitidos sem reenvio automático.

## Critérios de aceite para implementação futura

| ID | Verificação esperada |
|---|---|
| UX-01 | Playwright/Chromium em 320, 390 e 1440 px: jornada pública completa sem rolagem horizontal da página, erros de layout, corte de textos ou perda de foco. Testar seleção, voltar e correção de dados. |
| UX-02 | Com um profissional elegível, não exigir etapa redundante; com vários, escolha explícita; com zero ou sem horários, estado vazio honesto e próximo passo disponível. |
| UX-03 | Ao mudar serviço, profissional ou data, horários apresentados pertencem ao novo filtro; rejeitar seleção antiga. Testar dia sem disponibilidade e navegação entre dias; nenhum horário fictício. |
| UX-04 | Conferência e confirmação refletem exatamente a reserva persistida e o estado de aprovação já existente. Testar ausência de valor/nome opcional e retorno para edição preservando estado permitido. |
| UX-05 | Painel diário em 320/390/1440 px: ordem cronológica, data correta, estados textuais, detalhe e retorno à mesma data. Se mantida semana desktop, preservar navegação clara e sem escrita pelo calendário. |
| UX-06 | Inclusão manual, bloqueio válido e inválido e cópia de horários funcionam por teclado e toque; confirmação aparece apenas após resultado real; opção copiada não reserva nem contém horário ocupado. |
| UX-07 | Teclado completo (Tab, Shift+Tab, Enter/Espaço), foco visível e não obstruído, ordem de foco coerente, nomes semânticos em controles; leitor de tela entende estado da seleção e mensagens úteis sem anúncios excessivos. |
| UX-08 | Contraste WCAG AA quando aplicável; estado não depende só de cor; alvo principal de toque desejado 44×44 CSS px (meta de projeto mais conservadora que 24×24 CSS px do mínimo AA 2.5.8); testar reflow a 320 CSS px. Axe ajuda na auditoria, mas não prova conformidade integral. |
| UX-09 | Em preferência de movimento reduzido, desativar transições/animações não essenciais e preservar conteúdo, estado e navegação. Testar comportamento sem JS para funções server-rendered que admitem fallback; medir carregamento antes/depois e evitar dependência pesada. |
| UX-10 | Duplo clique e duas sessões concorrentes no mesmo intervalo: não criar dois agendamentos conflitantes; conflito exibido com clareza e navegação de retorno. Intervalos adjacentes e outro profissional continuam conforme regra. Reusar testes de concorrência PostgreSQL de #28. Não alegar idempotência/repetição segura se não provada; investigar perda de resposta antes de alterar fluxo. |
| UX-11 | Verificar CSRF, isolamento de estabelecimentos, dados fictícios nos testes, ausência de PII em URL/HTML público e capturas. Confirmar que não há novas rotas de exposição, consultas indevidas ou alteração de autenticação. |
| UX-12 | Antes de entregar: rodar testes Java relevantes e testes de navegador com dados sintéticos, registrar versão/resultado e capturas nas duas larguras; comparar com base. Se notado problema em fluxo/segurança, corrigir ou registrar bloqueio antes de propor deploy. |

WCAG relevantes: 1.4.1 (uso de cor), 1.4.3 (contraste), 1.4.10 (reflow), 2.1.1 (teclado), 2.4.7 e 2.4.11 (foco), 2.5.8 (tamanho do alvo), 4.1.3 (mensagens de status). Conferir também 2.3.3 (movimento por interação, AAA) como meta de conforto. Nenhum teste foi executado por esta documentação.

## Sequência de trabalho

1. Inventariar telas reais e componentes existentes, capturar linha de base e observar gargalos; aplicar mudanças com patches pequenos em escopos independentes (público, painel, feedback/movimento).
2. Integrar e validar a navegação, o CSS e as regras atuais juntas. Testar regressões antes de sugerir publicação.
3. Manter WhatsApp automatizado, pagamento/Pix real, QR Code, webhook, marketing, planos e novos recursos de negócio fora desta etapa. A opção Pix demonstrativa existente não passa a cobrar; nenhum estado fictício de pagamento confirmado.
4. Entregar prévia com dados sintéticos, documentação e evidência de testes. Publicação somente após autorização; não alterar Render, Neon ou dados da barbearia no trabalho de pesquisa.
