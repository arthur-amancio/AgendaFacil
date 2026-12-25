# Segurança

## Spring Security

O projeto usa Spring Security com login por formulário para o painel administrativo. Rotas públicas são limitadas a login, assets, erro e fluxo público de agenda em `/agenda/**`. Rotas `/panel/**` exigem autenticação.

Não remover Spring Security nem alterar a regra de autenticação sem revisão explícita.

## CSRF

CSRF permanece ativo pela configuração padrão do Spring Security. Formulários POST devem enviar o token CSRF gerado pelo Thymeleaf/Spring Security.

Não desabilitar CSRF para resolver erro de formulário; corrigir o formulário ou teste.

## BCrypt

Senhas administrativas são armazenadas como hash BCrypt. O `PasswordEncoder` configurado é `BCryptPasswordEncoder`.

O provisionamento gera a credencial inicial com `SecureRandom` e nunca a recebe por argumento ou variável de ambiente. A credencial só é disponibilizada depois do commit, uma única vez, por console interativo ou arquivo novo com permissão `0600`. Consulte `docs/PROVISIONING.md`.

## Senhas e variáveis de ambiente

Não salvar senha real no código, em documentação ou em migrations novas. Use variáveis de ambiente para configuração sensível:

- `DB_URL`
- `DB_USERNAME`
- `DB_PASSWORD`
- `APP_TIME_ZONE`
- `APP_BOOKING_IP_MODE` (`LEGACY_REMOTE_ADDR` ou `UNKNOWN`; padrão legado)

Em producao, todas essas variaveis sao obrigatorias, nao possuem fallback e sao
validadas antes da inicializacao do banco. Mensagens de falha identificam apenas
o nome da configuracao ausente, sem registrar o valor de secrets.

No modo `UNKNOWN`, o IP não é usado como identidade nem persistido nas
tentativas ou reservas públicas. A aplicação exige modo protegido e orçamento
por sessão/loja ativos no estabelecimento, além da revisão pública vinculada à
sessão. Limites por telefone, honeypot, capacidade pendente e idempotência
continuam valendo. O orçamento compartilhado pode ser consumido e indisponível
para clientes legítimos; essa configuração requer decisão operacional e não
deve ser ativada automaticamente.

As migrations historicas V1 e V5 contem dados locais de demonstracao e nao devem
ser reescritas, pois podem ter sido aplicadas em bancos existentes. A V7 desativa
o estabelecimento `agenda-demo`, todos os seus usuarios e a credencial conhecida.
Ela tambem substitui o hash historico por um valor que nao e aceito pelo encoder.

Para desenvolvimento local, os dados so sao reativados quando os profiles `dev`
e `demo` estao explicitamente ativos e `prod` esta ausente. Qualquer outra
combinacao repete a neutralizacao de forma idempotente a cada inicializacao;
assim, um banco usado anteriormente como demo nao mantem a credencial ativa ao
iniciar em staging, QA ou producao. Nunca use `demo` em uma instalacao publicada.

Antes de atualizar um banco ainda anterior a V5, consulte `flyway_schema_history`
e verifique os registros com IDs fixos usados por ela: estabelecimento 1,
servicos 1 a 4 e profissionais 1 a 3. A V5 historica usa atualizacoes por ID e
`ON CONFLICT (id) DO UPDATE`; se algum desses IDs ja contiver dado real,
interrompa o deploy, faca backup e resolva a colisao antes de executar as
migrations.

A V10 adiciona unicidade case-insensitive em `users_app(lower(email))`, alinhada ao login por e-mail sem distinção de caixa. Antes do deploy, execute o preflight documentado em `docs/PROVISIONING.md`; duplicidades existentes fazem a migration falhar sem alterar usuários.

## Proteção contra acesso cruzado

O isolamento principal é por `establishmentId`.

- O painel obtém o estabelecimento pelo usuário autenticado.
- Operações administrativas buscam registros por `id + establishmentId`.
- Serviços, profissionais, bloqueios e agendamentos do painel não devem ser carregados apenas por `id`.
- A página pública resolve o estabelecimento pelo slug e usa esse `id` nas consultas seguintes.

Essa regra impede que o estabelecimento A aprove, cancele, liste ou altere dados do estabelecimento B.

## Controle por establishmentId

Toda regra que lê ou altera dados de negócio deve receber ou derivar o `establishmentId` confiável:

- no painel, do usuário autenticado;
- na agenda pública, do slug ativo;
- nunca de um campo livre enviado pelo cliente final.

## Ações administrativas

Ações críticas do painel continuam por POST e protegidas por CSRF. A criação manual, aprovação, recusa, cancelamento, falta e conclusão usam o estabelecimento do usuário autenticado e registram auditoria.

## Antifraude por telefone/IP

A confirmação pública registra cada decisão de `BookingGuardService` em transação própria sob lock do estabelecimento. Por padrão, a próxima tentativa é recusada após 3 tentativas por telefone ou 10 por IP na última hora. Os valores são configuráveis por estabelecimento. Recusas também entram na janela e podem prolongar o bloqueio. A reserva readquire o lock e revalida a disponibilidade em outra transação. Se a reserva falhar, inclusive por falha técnica posterior, a tentativa permanece. Erros anteriores à chamada do guard não entram na contagem.

No [staging Render](DEPLOYMENT-RENDER.md), o IP é compartilhado. A cota pode atingir clientes legítimos da mesma loja. Antes de promover a mudança, avaliar o impacto e definir retenção para telefone e IP em `booking_attempts`. A janela de contagem não apaga os registros.

## Honeypot

O formulário público possui um campo honeypot. Se ele vier preenchido, a tentativa é tratada como suspeita e a reserva não é criada.

## Logs

Logs de suspeita registram estabelecimento e motivo, sem gravar nome, telefone completo ou outros dados sensíveis. Manter essa política em novas regras.

## Cliente final sem senha

O cliente final não precisa de senha porque não acessa um painel com dados privados. Ele apenas solicita agendamento por link público. A identificação operacional é feita por telefone normalizado + estabelecimento, e ações sensíveis continuam no painel autenticado do estabelecimento.
## Configuracoes e antifraude

As configuracoes do estabelecimento sao salvas por POST em `/panel/settings`, com CSRF ativo. O `establishmentId` vem do usuario autenticado, nao do formulario.

`BookingGuardService` usa limites por estabelecimento para tentativas por telefone e por IP em 1 hora. Isso evita que excesso de tentativas em um estabelecimento afete outro.

O agendamento publico tambem valida limite de horarios futuros por telefone, bloqueio por faltas e servicos longos. Mensagens para cliente final continuam simples e nao expoem detalhes internos de antifraude.

## Validação de catálogo e slot

O serviço, o profissional e o vínculo entre eles são sempre buscados pelo `establishmentId` confiável. O cliente pode enviar IDs no formulário público, mas o backend rejeita profissional sem vínculo com o serviço escolhido.

O horário enviado no POST público ou manual também é revalidado no backend. A aplicação não confia apenas nos links renderizados pelo HTML para decidir disponibilidade.

## Fronteira HTTP de erros

Somente exceções da hierarquia `BusinessException` possuem mensagem pública controlada. `InvalidRequestException` representa entrada inválida (HTTP 400), `ResourceNotFoundException` representa recurso ausente ou indisponível (HTTP 404) e `StateConflictException`, incluindo `BookingConflictException`, representa conflito de estado (HTTP 409).

Mensagens de Bean Validation só são reaproveitadas quando vêm de constraints Jakarta conhecidas. Qualquer outra exception é tratada como erro interno: o stacktrace fica no log, a resposta usa HTTP 500 e uma mensagem fixa. A camada web não publica `getMessage()` de exceptions arbitrárias e não usa palavras bloqueadas como mecanismo de sanitização.

POSTs do painel preservam Post/Redirect/Get para manter a operação segura contra reenvio. Nesses redirects, apenas mensagens de `BusinessException` ou de constraints controladas podem virar flash attribute.

## Headers HTTP

O `SecurityConfig` envia headers para reduzir risco de clickjacking, sniffing e vazamento de origem:

- `Content-Security-Policy` com `default-src 'self'`, `frame-ancestors 'none'` e `object-src 'none'`.
- `Strict-Transport-Security` para producao em HTTPS.
- `X-Content-Type-Options: nosniff`.
- `X-Frame-Options: DENY`.
- `Referrer-Policy: strict-origin-when-cross-origin`.

A CSP permite `style-src 'self' 'unsafe-inline'` porque o fluxo Thymeleaf atual usa estilos inline em alguns pontos. Scripts continuam limitados a `'self'`.

## Cookies de sessao

O cookie de sessao chama `AGENDAFACIL_SESSION`, usa `httpOnly=true`, `sameSite=strict` e timeout de 30 minutos.

O profile `dev`, ativado explicitamente, usa `secure=false` para funcionar em HTTP local. Sem profile o sistema nao seleciona configuracao de desenvolvimento. Em producao, use `SPRING_PROFILES_ACTIVE=prod` e HTTPS; nesse profile o cookie fica `secure=true`.

## Protecao contra forca bruta no login

`LoginAttemptService` registra tentativas administrativas sem salvar senha. O sistema bloqueia temporariamente:

- 5 falhas para o mesmo e-mail em 15 minutos;
- 10 falhas para o mesmo IP em 15 minutos;
- bloqueio por 15 minutos.

O login usa mensagens genericas e nunca revela se o e-mail existe.

## Validacao de formularios

Forms publicos e administrativos usam Bean Validation como primeira barreira para campos obrigatorios, tamanhos maximos, telefone, datas, duracao e preco. As regras criticas continuam nos services.

Erros de validacao devem voltar como mensagens humanas e nao podem exibir stacktrace, nome de classe, SQL, payload ou enum cru.

## Testes de isolamento

O isolamento multi-tenant possui testes automatizados para impedir que um estabelecimento altere dados de outro por ID real. Novas operacoes administrativas devem manter consultas por `id + establishmentId`.

## Reenvio da confirmação pública

Cada revisão emite um nonce aleatório para o formulário POST. A sessão mantém um segredo aleatório e até oito revisões por 30 minutos, descartando vencidas e depois a mais antiga. O HMAC-SHA-256 vincula nonce, loja, serviço, profissional, dia, hora, nome aparado, telefone normalizado e honeypot. A chave e o identificador de sessão não entram na tabela, nos logs ou na URL. Após perda da sessão, reinício sem persistência ou descarte da revisão, confira se já há reserva antes de revisar novamente. Uma nova revisão gera uma nova tentativa.

A primeira transação grava a tentativa e a admissão ou recusa sob lock da loja. A segunda pode ser concluída por qualquer reenvio válido da mesma admissão. Antes do commit, um rollback deixa a admissão disponível para revalidar o horário e a capacidade. Após o commit, a referência aponta para o mesmo comprovante, mesmo se a resposta se perder. Uma recusa do guard continua recusada.

A V13 guarda apenas loja, HMAC, decisão, instante e referência da reserva. A cada confirmação válida, o banco remove até 100 registros com mais de 24 horas. A remoção pode atrasar sem tráfego. A validade da revisão independe da limpeza. Esta política não altera a retenção de booking_attempts.

## Orçamento opcional de confirmações públicas

Desligado por padrão. No painel da loja, informe os dois limites (1 a 200 envios cada, sessão até o total da loja) e uma janela de 1 a 60 minutos. A faixa acompanha o máximo técnico do controle de acesso por hora e limita a quantidade de sessões ativas. Escolha valores com base no pico legítimo, nos pedidos de famílias e no tempo de atendimento. Nenhum valor é preenchido automaticamente.

A primeira confirmação nova abre uma janela comum pelo relógio do PostgreSQL. A duração configurada vale para a próxima janela, os limites são consultados a cada envio novo. Desativar não apaga contadores ativos. Sob o lock da loja, o registro da V13 tem precedência inclusive após mudanças de configuração. A V14 verifica a loja antes da sessão. Se houver saldo nos dois, a transação consome uma unidade de cada e registra a tentativa e a decisão do guard, inclusive quando ele recusa por telefone, IP ou honeypot. Uma falha técnica antes do commit desfaz o conjunto. Um reenvio reconhecido pela V13 não volta a consumir saldo.

Sem saldo, a confirmação recebe uma mensagem temporária. Não grava tentativa, decisão ou nova sessão, nem prolonga o prazo. A mesma revisão ainda válida pode ser reenviada depois da janela. Revisões vencidas exigem nova revisão. O total da loja pode impedir temporariamente pedidos legítimos. O painel e a criação manual seguem disponíveis. Uma sessão não identifica uma pessoa. O limite por IP permanece ativo, inclusive em redes compartilhadas.

A tabela guarda loja, escopo (loja ou HMAC específico da loja com o segredo da sessão), contagem e vencimento. Há no máximo uma linha por sessão admitida e uma geral por loja na janela. Cada confirmação nova remove até 100 linhas vencidas globalmente. Sem tráfego a exclusão física pode demorar, mas linhas vencidas já não contam. As políticas das tabelas anteriores permanecem independentes.
