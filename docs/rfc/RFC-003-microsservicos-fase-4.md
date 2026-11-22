# RFC-003 — Decomposição em microsserviços para a Fase 4

- **Título:** RFC-003 — Decomposição em microsserviços para a Fase 4.
- **Status:** Parcialmente decidida: fronteiras e responsabilidades da alternativa A, regras de cobrança/fechamento, Saga orquestrada e hospedagem do coordenador em Atendimento/OS aprovadas pelo time; demais escolhas em investigação.
- **Data:** 22/11/2026.
- **Origem:** [F4-01 no Trello](https://trello.com/c/dg5ozfVf).
- **ADR relacionada:** [ADR-003 — fronteiras dos microsserviços](../adr/ADR-003-fronteiras-microsservicos-fase-4.md), aceita pelo time no escopo da distribuição de responsabilidades.
- **ADR complementar:** [ADR-004 — cobrança única por OS](../adr/ADR-004-cobranca-unica-por-os.md), aceita pelo time para consolidação financeira e bloqueio de fechamento por adicionais pendentes.
- **ADR complementar:** [ADR-005 — Saga orquestrada](../adr/ADR-005-saga-orquestrada.md), aceita pelo time somente quanto ao estilo de coordenação.
- **ADR complementar:** [ADR-006 — coordenador em Atendimento/OS](../adr/ADR-006-coordenador-no-atendimento-os.md), aceita pelo time quanto à hospedagem e ao deploy compartilhado.

## 1. Contexto e Problema

O AutoFlow mantém regras de OS, diagnóstico, orçamento, execução, estoque e entrega num backend Spring Boot com persistência PostgreSQL. Existem repositórios independentes de infraestrutura, banco e autenticação, mas isso não equivale aos três microsserviços de negócio exigidos pela Fase 4.

O enunciado exige serviços com repositório, infraestrutura e banco próprios, SQL e NoSQL no conjunto, mensageria, Saga com compensação, integração Mercado Pago, qualidade e CI/CD independente em Kubernetes. A matriz de requisitos e suas fontes fundamentam esta análise. Os exemplos OS/Billing/Execution do enunciado e os nomes dos cards existentes não constituem decisões aprovadas.

### Objetivos e não objetivos

Analisar fronteiras e dados, contratos, transações distribuídas, recuperação, autenticação e migração. Produzir uma decisão revisável antes de detalhar implementação. Esta RFC não seleciona tecnologias, não remove funcionalidades e não autoriza deploy ou alterações no Trello.

### Regras já confirmadas

O time definiu pagamento após o reparo e antes da entrega; também permitiu adaptar funcionalidades quando necessário, sem selecionar adaptações específicas. Após aprofundar a alternativa A, o time aprovou a distribuição: Atendimento/OS controla clientes, veículos, abertura, histórico global, acompanhamento e entrega; Orçamento/Cobrança controla orçamentos, versões, aprovação, valores aceitos e pagamentos; Diagnóstico/Execução controla diagnóstico, catálogo, preços de referência, peças, estoque e reparos. O time também aprovou Saga orquestrada e coordenador como módulo interno de Atendimento/OS, compartilhando deploy. Se houver necessidade, a localização poderá evoluir futuramente. Limites e quantidade de cada Saga, compensações, timeouts, engine, broker e identidade permanecem pendentes.

## 2. Proposta / Solução

O time decidiu consolidar o principal e os adicionais aprovados em uma cobrança por OS, após o reparo e antes da entrega, conforme ADR-004. Os reparos já aprovados podem continuar, mas a conclusão da OS e a geração da cobrança aguardam a decisão sobre todos os adicionais pendentes. Adicionais aprovados precisam ser executados; recusados ficam fora da execução e da cobrança. A sincronização entre serviços, ausência prolongada de resposta, tentativas de pagamento e modalidade Mercado Pago continuam abertas.

O time também decidiu manter o diagnóstico gratuito na recusa do orçamento principal, antes de executar os reparos. Essa OS encerra sem obrigação financeira por diagnóstico/reparo recusado e não aguarda pagamento para entrega. O modelo deve distinguir esse encerramento da OS reparada que aguarda quitação, sem alterar a exigência de pagamento desta última.

Após recusa confirmada do pagamento, o time autorizou tanto cliente quanto atendente a iniciar uma nova tentativa da mesma cobrança. Limites, concorrência, autorização detalhada e reconciliação de pagamentos pendentes/desconhecidos continuam em investigação.

A comparação entre orquestração e coreografia foi concluída: o time aprovou orquestração conforme ADR-005. O time decidiu hospedar o coordenador como módulo interno de Atendimento/OS, compartilhando deploy, conforme ADR-006; uma evolução futura poderá ser considerada se surgir necessidade. Framework, broker, banco, limites de cada Saga, compensações e timeouts continuam pendentes.

A alternativa A e a distribuição de responsabilidades estão aprovadas na ADR-003. A análise do código, as decisões e as dependências dos cards estão registradas nesta RFC e nas ADRs relacionadas. As interações e regras ainda abertas não foram aprovadas automaticamente.

O desenho a aprovar deve definir:

- transições e contratos entre o estado global da OS e estados locais, respeitando as responsabilidades aprovadas;
- regras da cobrança após o reparo e da condição de entrega, incluindo adicionais e resultado desconhecido de pagamento;
- limites da Saga, compensações possíveis, retentativas, esperas humanas e recuperação após reinício;
- persistência própria e credenciais isoladas, sem consultas a bancos de outros serviços;
- comunicação HTTP/eventos, contratos versionados, publicação confiável e efeitos idempotentes;
- identidade, autorização, rotas públicas/autenticadas e acesso entre serviços;
- repositórios, infraestrutura, pipelines, observabilidade e estratégia de migração.

As ADRs existentes sobre Clean Architecture, Kubernetes/Terraform, PostgreSQL, API Gateway e New Relic compõem a base documental. A ADR de autenticação declara ausência de aprovação histórica localizada. Não se presume aprovação nova nem se substituem registros existentes; mudanças materiais devem indicar quais decisões anteriores são complementadas ou supersedidas.

## 3. Alternativas Consideradas

| Decisão | Alternativas e estado | Critério de avaliação |
|---|---|---|
| Fronteiras | A aceita: Atendimento/OS, Orçamento/Cobrança e Diagnóstico/Execução com estoque; alternativas B/C não selecionadas, conforme ADR-003 | Coesão, invariantes atuais, autonomia de mudança e custo operacional de mais um serviço |
| Cobrança | Única por OS aceita na ADR-004; cobranças separadas por orçamento não selecionadas | Composição do total autorizado, rastreabilidade e verificação financeira para entrega |
| Saga | Orquestração aceita na ADR-005 e hospedagem em Atendimento/OS aceita na ADR-006; quantidade e limites dos processos ainda em discussão | Comparar uma Saga longa por OS com Sagas por compromissos/fases, considerando esperas humanas, efeitos irreversíveis e correlação |
| Dados | SQL/NoSQL alocados segundo operações de cada fronteira | Invariantes, consultas, atualização concorrente, migração e isolamento |
| Comunicação | REST para operações que exigem resposta imediata e eventos/comandos assíncronos para o fluxo distribuído | Falhas parciais, temporalidade, compatibilidade e consistência |
| Broker | RabbitMQ/SQS; Kafka se houver necessidade concreta adicional | Permissões/ambiente, ordem, distribuição, recuperação, experiência e operação |
| Migração | Extração incremental ou corte coordenado | Preservação de dados, coexistência, testes, reversibilidade e janela de indisponibilidade |

O time aprovou A e sua distribuição de responsabilidades. B e C não foram selecionadas para a decomposição aprovada; permanecem como alternativas documentadas na ADR-003. A cobrança única, o bloqueio do fechamento por adicionais pendentes e a gratuidade do diagnóstico na recusa principal foram aprovados na ADR-004. A Saga orquestrada e sua hospedagem em Atendimento/OS foram aprovadas nas ADR-005/006. Permanecem em discussão os limites e a quantidade das Sagas, recuperação de falhas de pagamento, estados do fluxo e mecanismos de fechamento entre serviços, antes de fechar persistência e comunicação.

## 4. Impactos e Riscos

| Componente | Impacto a analisar |
|---|---|
| `autoflow` e futuros serviços | Separar transações locais, entidades e APIs; preservar/adaptar frontend, consultas e fluxos públicos |
| `autoflow-db` | Redefinir provisionamento, acesso, migração, backup e recuperação dos bancos próprios |
| `autoflow-lambda` | Resolver consultas atuais a usuários/clientes sem violar ownership; avaliação DynamoDB permanece opcional |
| `autoflow-infra` | Integrar rotas e workloads independentes, mensageria, permissões e observabilidade; decidir limites da base compartilhada |

Riscos centrais: dois donos do estado da OS; mensagens perdidas ou repetidas; cobrança duplicada; entrega sem confirmação de pagamento; autorização desatualizada; migração com duas fontes de verdade; compensação inadequada após reparo físico. Custos, throughput, latência e disponibilidade não foram medidos. As condições do laboratório também permanecem pendentes.

## 5. Plano de Migração / Rollout

O plano executável depende das decisões arquiteturais ainda abertas. Para comparar as alternativas, levantar histórico a preservar, contratos do frontend, donos das tabelas, janela de mudança e critérios de corte. Uma eventual coexistência precisa definir quem escreve cada dado e como reconciliar diferenças, evitando introduzir escrita dupla sem estratégia aprovada.

O rollback deve tratar código/rotas, dados e efeitos externos separadamente. Um retorno de versão não desfaz reparo físico ou cobrança confirmada. Antes de mudar tráfego, validar dados migrados e cenários de recuperação. Nenhuma operação de migração, provisionamento ou implantação integra esta etapa documental.

## 6. Critérios de Aceite e Métricas

| Critério para concluir a decisão | Estado |
|---|---|
| Requisitos e cards existentes relacionados às evidências do código | Investigação inicial registrada nesta RFC |
| Fronteiras e distribuição de responsabilidades expressamente aprovadas | Concluído no escopo da ADR-003; identidade e adaptações funcionais continuam pendentes |
| Fluxo de pagamento, entrega e compensações detalhado | Momento, cobrança única, bloqueio por adicionais pendentes e diagnóstico gratuito na recusa principal confirmados; fechamento distribuído, falhas, compensações e demais exceções pendentes |
| Estilo e hospedagem da Saga escolhidos e registrados | Concluídos nas ADR-005/006; quantidade e limites das Sagas, compensações, timeouts e recuperação detalhada continuam pendentes |
| Dados SQL/NoSQL, broker, contratos e segurança escolhidos com justificativa | Pendente |
| Migração, rollback, testes por serviço, BDD e evidências de deploy definidos | Pendente |
| ADR registra decisão expressa, com referências recíprocas e impactos multirrepositório | ADR-003 aceita para fronteiras, ADR-004 para cobrança e regras correlatas, ADR-005 para o estilo da Saga e ADR-006 para a hospedagem; demais decisões seguem em investigação |
| Tasks dependentes são derivadas apenas de decisões aplicáveis aprovadas | Gate de trabalho; nenhum card novo criado. F4-01 e F4-10 foram atualizados somente para refletir decisões aprovadas |

A cobertura mínima de 80% por serviço é requisito de entrega, não resultado desta investigação. A aprovação documental também não comprova implantação, testes ou estado de recursos externos.

## Referências

- [Arquitetura atual](../architecture.md).
- [RFC-002 — Kubernetes e Terraform](RFC-002-kubernetes-terraform.md).
- [Board da Fase 4](https://trello.com/b/eNerq9lT/autoflow).
