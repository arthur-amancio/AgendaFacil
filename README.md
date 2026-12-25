# AgendaFácil Pro

![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.1.1-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Ready-2496ED?logo=docker&logoColor=white)

Sistema web de agendamento para pequenos estabelecimentos e profissionais de serviços. O cliente agenda sem criar conta, enquanto o estabelecimento administra os atendimentos em um painel protegido.

> **Status:** projeto de portfólio em desenvolvimento.

## Visão do produto

| Quem utiliza | Objetivo |
|---|---|
| Cliente | Escolher um horário na página pública, sem criar uma conta. |
| Estabelecimento | Administrar a agenda em um painel autenticado. |

A aplicação combina páginas renderizadas no servidor, regras de agendamento, autenticação e persistência relacional. O repositório também documenta a configuração de produção, o proxy reverso e os endpoints internos de saúde.

[Funcionalidades](#funcionalidades) · [Execução local](#como-executar) · [Configuração](#variáveis-de-ambiente) · [Deploy](docs/DEPLOYMENT.md) · [Piloto para barbearias](docs/PILOTO-BARBEARIA.md)

O [piloto para barbearias](docs/PILOTO-BARBEARIA.md) descreve a agenda diária no celular, o agendamento manual para clientes de fora do site e a proposta de copiar horários para o WhatsApp. Ele separa o que já existe do que ainda precisa ser implementado e testado. O [roteiro operacional](docs/ROTEIRO-OPERACIONAL-BARBEARIA.md) reúne o plano do piloto de um mês, da marcação ao recebimento, e os testes antes de liberar [WhatsApp e planos por barbearia](docs/WHATSAPP-E-PLANOS.md).

## Funcionalidades

- página pública de agendamento;
- painel administrativo autenticado;
- cadastro e organização de horários;
- persistência com PostgreSQL;
- validação de dados;
- proteção com Spring Security e CSRF;
- versionamento do banco com Flyway;
- dados de demonstração para desenvolvimento local;
- workflow de integração contínua no GitHub Actions.

## Stack

- Java 17
- Spring Boot 4.1.1
- Spring MVC e Thymeleaf
- Spring Security
- Spring Data JPA
- PostgreSQL e Flyway
- Maven
- Docker Compose

## Como executar

~~~bash
git clone https://github.com/arthur-amancio/AgendaFacil.git
cd AgendaFacil
cp .env.example .env
~~~

Defina um valor não vazio para DB_PASSWORD no arquivo .env. Em seguida, inicie o banco:

~~~bash
docker compose up -d
~~~

Use a mesma senha ao iniciar a aplicação.

Linux/macOS:

~~~bash
export DB_PASSWORD="<mesmo valor definido no .env>"
export SPRING_PROFILES_ACTIVE="dev"
mvn spring-boot:run
~~~

PowerShell:

~~~powershell
$env:DB_PASSWORD="<mesmo valor definido no .env>"
$env:SPRING_PROFILES_ACTIVE="dev"
mvn spring-boot:run
~~~

O profile `dev` e obrigatorio para usar os defaults locais. A aplicacao nao ativa
nenhum ambiente implicitamente. Para habilitar o tenant de demonstracao no banco
local, use explicitamente `dev,demo`. Qualquer outra combinacao, inclusive `demo`
isolado ou junto de `prod`, mantem a credencial historica desativada.

Acesse:

- agenda pública demo, quando iniciado com `dev,demo`: http://localhost:8080/agenda/agenda-demo
- painel: http://localhost:8080/panel

## Variáveis de ambiente

| Variável | Descrição |
|---|---|
| DB_URL | URL JDBC do PostgreSQL |
| DB_USERNAME | usuário do banco |
| DB_PASSWORD | senha do banco; obrigatória e sem fallback em produção |
| APP_TIME_ZONE | timezone da aplicação e da sessão PostgreSQL; obrigatório em produção |
| APP_BOOKING_IP_MODE | `LEGACY_REMOTE_ADDR` (padrão) ou `UNKNOWN` para ignorar IP em reservas públicas |
| SPRING_PROFILES_ACTIVE | use `dev` localmente, `dev,demo` apenas para demo local e `prod` em produção |

Em producao, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` e `APP_TIME_ZONE` devem ser
fornecidos explicitamente antes de iniciar com `SPRING_PROFILES_ACTIVE=prod`.
Valores ausentes, vazios ou timezone invalido recusam o startup. Os profiles
`prod,dev`, `prod,demo` e provisioning sem `prod` tambem sao recusados.

`APP_BOOKING_IP_MODE` aceita somente `LEGACY_REMOTE_ADDR` ou `UNKNOWN` e o
padrão mantém o comportamento legado. `UNKNOWN` não usa cabeçalhos do cliente,
loopback ou endereço remoto como identidade, nem grava IP em tentativas/reservas
públicas. Nesse modo, cada estabelecimento precisa ativar o modo protegido de
pendências e o orçamento explícito por sessão/loja; sem ambos, a solicitação
pública é recusada com orientação para falar com o estabelecimento. Isso não
altera limites do painel, reservas manuais ou confirmadas. O orçamento da loja
é compartilhado e pode ficar indisponível temporariamente para clientes
legítimos. Esta opção não deve ser ativada em produção sem decisão operacional
e validação do caminho de ingresso de rede.

Em producao, a aplicacao escuta somente em `127.0.0.1` e deve receber trafego
exclusivamente de um proxy reverso local. Esse proxy deve remover quaisquer
headers `X-Forwarded-*` enviados pelo cliente e escrever seus proprios
`X-Forwarded-For`, `X-Forwarded-Proto` e, quando aplicavel,
`X-Forwarded-Host`. O unico proxy confiavel pela aplicacao e
`127.0.0.1/32`; conexoes de outras origens nao podem controlar o IP remoto nem
marcar uma requisicao HTTP como HTTPS.

### Health interno e encerramento

Em producao, o servidor principal permanece em `127.0.0.1:8080` e o Actuator
escuta separadamente em `127.0.0.1:8081`. Somente os endpoints abaixo existem
por HTTP e podem ser consultados sem login pela infraestrutura local:

- `/actuator/health`;
- `/actuator/health/liveness`, composto apenas por `livenessState`;
- `/actuator/health/readiness`, composto por `readinessState` e `db`.

Uma falha do PostgreSQL derruba readiness, mas nao liveness. As respostas nunca
mostram componentes ou detalhes internos. Nao existe shutdown HTTP; o processo
usa graceful shutdown nativo com limite de 20 segundos. O procedimento manual
de instalação do JAR, systemd e Caddy está em [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md).

O arquivo .env é ignorado pelo Git. Não publique senhas reais no código, nas migrations ou na documentação.

## Autor

Desenvolvido por [Arthur Amancio Francisco](https://www.linkedin.com/in/arthur-amancio-francisco/) como projeto de estudo e portfólio.
