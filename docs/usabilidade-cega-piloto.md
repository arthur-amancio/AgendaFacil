# AgendaFácil — teste cego de usabilidade do painel e próximo ciclo visual

## Escopo e condições

Referência imutável: [PR #33, commit d9b604c](https://github.com/arthur-amancio/AgendaFacil/commit/d9b604c380e4b09af4e55c35b893696fd23749a2). Foi utilizado o JAR correspondente ao SHA exato, produzido na [CI #51700525934](https://github.com/arthur-amancio/AgendaFacil/actions/runs/51700525934), com PostgreSQL 16.16 local descartável e Chromium 158. Não foi usado Render, Neon ou banco de produção. Foram criadas 26 reservas fictícias pelo fluxo real: 14 em 25/12/2026, seis em 26/12 e seis em 27/12. Pix real e bot continuam inativos; nenhuma cobrança. Todas as pessoas mencionadas são nomes sintéticos usados nas jornadas.

Dois avaliadores independentes, sem contexto anterior do produto, interagiram apenas por tela (capturas, cliques, digitação e rolagem). Não leram código nem DOM e não receberam ajuda durante a tarefa. Trata-se de uma avaliação exploratória simulada, não de pesquisa com clientes humanos. A velocidade é percepção, não medição de latência. Os resultados não implicam plena conformidade WCAG nem certificam segurança ou desempenho global.

## Resultados observados

| Jornada | Resultado | Interações e dificuldades | Facilidade | Clareza | Velocidade percebida | Geral |
|---|---|---|---:|---:|---:|---:|
| 1 — encontrar reserva no painel | Camila Ribeiro, 09:30, Confirmado, localizada sem ajuda | 8 interações incluindo login; zero caminhos errados. | 8 | 8 | 8 | 8 |
| 2 — realizar inscrição no painel | Marina Teste, 25/12/2026, 09:00–09:30, Pendente, inscrita no painel; total do dia passou de 14 para 15 atendimentos | 16 interações, sendo 9 cliques, 3 rolagens, 2 teclas, 2 digitações; 2 hesitações. | 8 | 9 | 9 | 8,5 |

A reserva da jornada 2 acrescentou um atendimento à agenda de 25/12/2026, que passou de 14 para 15; o número 15 representa a contagem de atendimentos no mesmo dia, não uma data. As notas são avaliações reportadas pelos agentes, em escala de 0 a 10, sem média populacional inferida.

### Fricções identificadas

1. Menu móvel ocupa cerca de 469 px de altura; empurra informações importantes abaixo da dobra.
2. Controle de data aparece abaixo dos botões; horários e referência temporal poderiam receber mais destaque.
3. Ao trocar de dia, o retorno ao topo interrompe a continuidade visual da agenda.
4. Input de data em inglês gera dúvida na interação em português brasileiro.
5. Na segunda jornada houve hesitação com o seletor de data em inglês e sugestões repetidas, mesmo tendo sido concluída.

## Plano de melhoria, sem mudança das regras de negócio

| Prioridade | Ajuste proposto | Resultado verificável |
|---|---|---|
| P0 | Menu compacto no mobile, com acesso inequívoco às ações existentes e comportamento acessível ao teclado. | Agenda e ações principais visíveis mais cedo, não perder função, navegação ou contexto. |
| P0 | Apresentação brasileira de data (rótulo, formato DD/MM/AAAA e dia da semana, quando couber) e horários em destaque. Tratar controles nativos que variam por navegador sem confundir o formato visual com o valor ISO aceito pelo servidor. | Data e próxima ação compreensíveis sem tradução mental, seleção válida e status legível. |
| P0 | Continuidade ao trocar dia; evitar retorno inesperado ao menu e preservar foco/estado de navegação apropriado; desduplicar sugestões quando forem realmente equivalentes. | Avaliador encontra o dia e a reserva sem rolagens/hesitações evitáveis. Não descartar horários legítimos nem ocultar erros. |
| P1 | Grade temporal semanal compacta, com horários e datas claras e distribuição por dia legível; usar lista priorizada no mobile quando visualização semanal não couber. | Dia cheio permanece legível, blocos possuem posição temporal e rótulo textual; ausência de um evento não implica horário disponível. Somente mostrar como livre o que o servidor confirmou. Sem alteração via drag-and-drop. |
| P1 | Imagem hero temática leve (barbearia), decorativa, sem texto incorporado nem foto ou marca de terceiros sem licença. Manter contraste e conteúdo útil independente da imagem. | A imagem não é condição para compreender a página, não atrapalha foco, não encobre texto; otimizar arquivo e medir efeito no carregamento. Testar imagem desabilitada e diferentes larguras. |

O trabalho deve preservar Java/Spring/Thymeleaf e contratos de reserva, bloqueio, conflito, autenticação, autorização e status. Não introduzir novos pagamentos, bot ou dependências pesadas nesta etapa. Se houver qualquer alteração de lógica, separar para revisão própria. Preservar a distinção de Pendente e Confirmado, inclusive no dia cheio.

## Protocolo de reteste cego

Usar nova versão exata e novo banco local fictício, com o mesmo volume de agenda e condições de teste documentadas, sem usar hospedagem ou informações reais. Avaliadores novos, sem exposição ao projeto, aos resultados anteriores ou às soluções propostas; tarefas descrevem apenas a intenção e os dados fictícios mínimos necessários. Interagir como usuário, sem inspeção de código/DOM e sem instruções sobre a localização de botões. Não orientar a nota ou esconder dificuldades.

Repetir jornadas equivalentes (localizar reserva em dia cheio e criar inscrição de cliente pelo painel), conservar o mesmo modo de contagem de interação e registrar separadamente login, clique, scroll, teclas e digitação. Documentar se a tarefa foi concluída sem ajuda, caminhos errados, hesitações, o estado final visto na tela e dúvidas não resolvidas. Registrar velocidade percebida em separado de eventual tempo de carregamento medido. Verificar final da inscrição com estado e horário corretos e sem cobrança.

Definir a rubrica antes da execução (0–10 por eixo):

| Eixo | Evidência e âncoras |
|---|---|
| Sucesso independente | 10: conclui corretamente sem ajuda; 5: parte concluída ou exige orientação; 0: não conclui ou resultado incorreto. |
| Facilidade | 10: ações naturais, sem caminho errado ou hesitação relevante; 5: múltiplas tentativas/retornos; 0: não consegue navegar. Anotar interações e dificuldades em todos os casos. |
| Clareza | 10: data, horário, status e próxima ação compreendidos sem dúvida; 5: ambiguidade que exige reinterpretação; 0: não compreende estado ou ação. |
| Velocidade percebida | 10: resposta imediata ou espera claramente comunicada, sem atrasos percebidos relevantes; 5: espera ou repetição perceptível; 0: bloqueio/ausência de retorno. Não confundir com métrica objetiva. |
| Legibilidade em dia cheio | 10: distingue eventos, datas e status à primeira leitura; 5: exige esforço para desambiguar; 0: não consegue localizar a informação essencial. |
| Geral | Nota independente do avaliador, fundamentada no percurso observado; não calcular média automaticamente nem induzir valor. |

Permitir notas intermediárias com justificativa; publicar notas brutas e evidência de atritos, mesmo que o resultado seja pior. A meta aspiracional é 10, não promessa nem condição para manipular avaliação. A comparação deve apontar mudanças que reduziram interações, erros e hesitações, e também regressões. Não apresentar o resultado de dois agentes como representativo de toda a população de usuários.

### Portões de qualidade

- Testar mobile (320 e 390 px) e desktop (1440 px), incluindo agenda cheia, troca de dia, estado vazio e contraste.
- Verificar foco, teclado, status independente de cor, feedback de erro e movimento reduzido.
- Rodar testes relevantes do backend e jornadas em navegador, com dados sintéticos, antes de recomendar uma publicação.
- Manter telefones, senhas, tokens, dados pessoais e instruções privadas fora da documentação, capturas e logs; nenhum dado real nem contato externo.
- Não publicar nem alterar Render, Neon ou ambiente de produção sem autorização específica.

Este documento registra resultados reportados e propostas; não executa novos testes e não muda código.
