# Staging descartável no Render e Neon

Preparação para demonstração técnica com **dados fictícios**, não para produção.
Nada é criado ao ler este guia. O ambiente Linux/systemd continua descrito em
[DEPLOYMENT.md](DEPLOYMENT.md).

## Serviço

- Criar **Docker Web Service**, plano **Free**, com deploy manual de SHA revisado
  e auto-deploy desligado. Usar a raiz como Docker context e
  `ops/render/Dockerfile` como Dockerfile Path. Não reutilizar ambiente de cliente.
- O Render termina TLS e redireciona HTTP para HTTPS. Apenas o proxy Go não-root
  recebe tráfego em `0.0.0.0:${PORT}` (padrão 10000). O Java executa exclusivamente
  em `prod` no loopback 8080; o Actuator continua no loopback 8081.
- Usar o endereço `.onrender.com` gerado automaticamente, sem domínio extra.
  O proxy exige o `RENDER_EXTERNAL_HOSTNAME` fornecido pelo Render para rotas da
  aplicação. O path HTTP do health deve ser **`/_render/ready`**: faz um GET interno
  ao readiness e devolve somente 204 ou 503 sem corpo. Actuator direto não é roteado.
- Não alterar `server.address`, cookies Secure, guards de ambiente ou permissões.
  O proxy descarta `Forwarded`, `X-Forwarded-*` e outros nomes de IP conhecidos;
  reconstrói apenas host canônico e HTTPS, confiando na topologia **Free**
  (o Render não permite ingress privado para esse plano). Nunca atribuir IP do
  visitante a uma cadeia fornecida por ele sem comprovar a origem/semântica da
  borda. Neste staging a API vê IP de loopback compartilhado e limites por IP
  são coletivos, sem desativá-los. Não oferecer a clientes reais até resolver
  atribuição de IP, disponibilidade, gestão de credenciais e backups.
- Free pode dormir após inatividade, reiniciar, não garante persistência local
  e não oferece shell nem job avulso. Não tente provisionar pela URL ou promover
  o plano como serviço de produção.

## Neon

Provisionar banco PostgreSQL 16 **isolado para staging**, novo e sem dados reais.
Usar o endpoint **direto** do Neon (sem `-pooler`), HTTPS para o painel do Render
e TLS verificado para PostgreSQL; não reutilizar a base de outro ambiente.
Variáveis do runtime, separadas de parâmetros de build:

| Variável | Conteúdo |
| --- | --- |
| `DB_URL` | `jdbc:postgresql://<endpoint-neon>/<banco>?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory` |
| `DB_USERNAME` | role desse banco conforme o Neon; migrations exigem DDL |
| `DB_PASSWORD` | senha armazenada no Render, nunca no Git, JAR, Dockerfile ou logs |
| `APP_TIME_ZONE` | `America/Sao_Paulo` |

O Dockerfile não declara `ARG` desses valores nem usa banco durante o build.
Testar a conexão JDBC do artefato com `sslmode=verify-full` e validar readiness;
não trocar para conexão sem verificação para contornar erro. Para credenciais
específicas, a distribuição de CA/role deve ser resolvida antes de continuar.

## Criar o primeiro acesso sem abrir o demo

1. Esperar o primeiro deploy saudável para confirmar migrations do banco
   **isolado**. Em `prod`, o tenant histórico `agenda-demo` e a credencial
   embutida ficam desabilitados pelas migrations; nunca ativar `dev,demo` no Render.
2. Em terminal local administrativo e controlado, baixar/verificar o JAR do **mesmo
   SHA** (artifact CI e checksum), fornecer variáveis Neon com segurança e seguir
   [PROVISIONING.md](PROVISIONING.md): `prod,provisioning`, comando `create-tenant`,
   flag e confirmação de slug. Usar nome/contato de teste autorizados e e-mail do
   operador autorizado. O comando gera senha forte e cria tenant inativo, não
   habilita servidor, não depende do shell Render e não grava senha nos logs.
3. Fazer login como OWNER e montar catálogo/horários com dados fictícios. Se
   necessário abrir a página pública, rodar `activate-tenant` localmente, com as
   mesmas guardas, só após revisar o catálogo. Não ativar o tenant legado, nem
   substituir o runbook por SQL ad hoc. Não enviar o link ou credencial a
   terceiros sem aprovação.

## Checklist de publicação

- CI do commit revisado, teste do container descartável e `/_render/ready` em
  HTTPS. Verificar redirecionamento HTTP→HTTPS, cookie Secure e bloqueio de
  `/actuator`, `/actuator/health` e `/actuator/health/readiness`.
- Conferir que `/agenda/agenda-demo` não se apresenta como agenda ativa. Usar apenas
  usuário criado para staging no teste mobile de login e horário.
- Conferir limites com dois clientes fictícios; se compartilhamento de IP ou
  cold start impedir a demonstração, manter local/desligar staging, em vez de
  reduzir os controles. Para rollback, trocar SHA somente se compatível com
  migrations já aplicadas; deploy antigo não desfaz mudança no banco.
- Os defaults das imagens fixam linha de runtime e Maven, não digest imutável.
  Para release reprodutível, revisar e fixar digests oficiais antes de promover.

Referências: [Render Web Services](https://render.com/docs/web-services),
[Render Free](https://render.com/docs/free),
[Render Health Checks](https://render.com/docs/health-checks),
[Render Docker](https://render.com/docs/docker) e
[Neon: conecte sua aplicação](https://neon.com/docs/connect/connect-from-any-app).
