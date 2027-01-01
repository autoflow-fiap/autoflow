# AutoFlow — regras funcionais da Fase 4

- **Estado:** regras aprovadas para implementação; implementação e validação operacional pendentes.
- **Escopo:** comportamento compartilhado dos três serviços de negócio e requisitos acadêmicos de arquitetura e entrega; contratos técnicos detalhados continuam em elaboração.
- **Rastreabilidade:** decisões arquiteturais e justificativas estão nas ADRs-003 a 010 e na RFC-003.

Este documento é a referência versionável para a equipe. Contratos de API, comandos, eventos e schemas devem detalhar estas regras sem criar uma segunda autoridade. O documento de investigação, a especificação interna completa e os handoffs ficam no repositório privado de artefatos de IA e não são necessários para implementar o produto. O PDF oficial da FIAP é a fonte primária do enunciado; a transcrição Markdown do workspace pode ser usada como referência textual.

A visão visual complementar está no [índice dos diagramas oficiais da arquitetura-alvo aprovada](diagramas/fase-4/README.md). Os diagramas distinguem a baseline existente da Fase 3, o alvo aprovado da Fase 4 e a fundação local preparada, ainda em validação complementar, da futura documentação *as built* de F4-12. A preparação não comprova serviços funcionalmente completos nem implantação AWS. Operações, eventos e mensagens são conceituais enquanto F4-02 não formalizar os contratos.

## 1. Fronteiras e autoridades

| Serviço | Responsabilidades e autoridade |
|---|---|
| Atendimento/OS | Clientes e veículos globais; abertura, filial e histórico da OS; autoridade sobre os dez estados globais; coordenação das Sagas; registro da confirmação de entrega física. |
| Orçamento/Cobrança (Billing) | Orçamentos e revisões; decisões comerciais e valores autorizados; congelamento do escopo; obrigação financeira única por OS; tentativas e reconciliação de pagamento. |
| Diagnóstico/Execução (Execution) | Diagnóstico; catálogo e preços de referência; estoque por filial; execução dos trabalhos; evidências operacionais imutáveis por compromisso e revisão. |

São exatamente três serviços de negócio. Cada um é autoridade dos próprios fatos e mantém banco e schema próprios. Nenhum serviço lê ou grava diretamente o banco de outro. O estado global da OS e o progresso técnico da Saga são conceitos separados.

## 2. Estados globais da OS

Atendimento/OS mantém exatamente estes dez marcos de negócio:

| Estado | Significado |
|---|---|
| `RECEBIDA` | OS aberta, identificada e vinculada a uma filial. |
| `EM_DIAGNOSTICO` | Diagnóstico iniciado. |
| `AGUARDANDO_ORCAMENTO` | Diagnóstico concluído, mas o orçamento principal ainda não está disponível para decisão. |
| `AGUARDANDO_APROVACAO` | Orçamento principal disponível e aguardando decisão do cliente. |
| `AGUARDANDO_EXECUCAO` | Orçamento principal aprovado; nenhum trabalho físico começou. |
| `EM_EXECUCAO` | Primeiro trabalho físico começou. Esperas, trabalho parcial, falta de peças, adicionais pendentes e recuperação não regridem este estado. |
| `FINALIZADA` | Trabalhos aprovados concluídos e fechamento comercial confirmado; permanece até a entrega física, inclusive durante tentativas ou reconciliação de pagamento. |
| `ENTREGUE` | Veículo fisicamente transferido após pagamento confirmado e autorização para a filial. |
| `ENCERRADA_SEM_REPARO` | Orçamento principal recusado antes de reparos; não há cobrança de diagnóstico nem do reparo recusado. Não significa retirada do veículo. |
| `ENTREGUE_SEM_REPARO` | Retirada física confirmada após encerramento sem reparo; não exige pagamento. |

Não criar estado global de pagamento, adicional pendente, estoque, recuperação ou espera por peças. Esses fatos permanecem nos serviços proprietários.

## 3. Transições e guardas

Transições não listadas são proibidas no fluxo inicial. Repetir idempotentemente o mesmo fato não cria nova transição ou efeito.

| Origem → destino | Fato autorizado e guardas |
|---|---|
| `RECEBIDA` → `EM_DIAGNOSTICO` | Execution confirma o início; OS e filial são válidas e a operação tem identidade estável. |
| `EM_DIAGNOSTICO` → `AGUARDANDO_ORCAMENTO` | Execution confirma diagnóstico concluído; isso não implica preço ou aprovação. |
| `AGUARDANDO_ORCAMENTO` → `AGUARDANDO_APROVACAO` | Billing disponibiliza o orçamento principal associado à OS e filial, efetivamente visível para decisão. |
| `AGUARDANDO_APROVACAO` → `AGUARDANDO_EXECUCAO` | Billing confirma aprovação do orçamento principal; preservar identidade da decisão e revisão. |
| `AGUARDANDO_APROVACAO` → `ENCERRADA_SEM_REPARO` | Billing confirma recusa antes de reparos; diagnóstico é gratuito, e o reparo recusado não é executado nem cobrado. A recusa não confirma retirada. |
| `AGUARDANDO_EXECUCAO` → `EM_EXECUCAO` | Execution confirma o primeiro início físico de trabalho aprovado, com filial compatível e reserva de estoque conforme a regra de execução. |
| `EM_EXECUCAO` → `EM_EXECUCAO` | Espera, retomada, trabalho parcial, adicional ou recuperação. Adicional pendente bloqueia conclusão; aprovado deve ser executado; recusado não é executado nem cobrado. |
| `EM_EXECUCAO` → `FINALIZADA` | Execution prova a conclusão de todos os compromissos aprovados e Billing confirma o congelamento e a obrigação consolidada. Não pode haver adicional pendente; as evidências devem cobrir exatamente os compromissos e revisões congelados. |
| `FINALIZADA` → `FINALIZADA` | Tentativa recusada, pendente ou desconhecida. Billing mantém autoridade financeira; estado desconhecido exige reconciliação antes de nova tentativa. |
| `FINALIZADA` → `ENTREGUE` | Atendente autorizado confirma a transferência física; consulta síncrona e autoritativa a Billing confirma pagamento. Indisponibilidade ou estado financeiro desconhecido bloqueia a entrega. |
| `ENCERRADA_SEM_REPARO` → `ENTREGUE_SEM_REPARO` | Atendente autorizado para a filial confirma retirada física; não exige pagamento. |
| `ENTREGUE` ou `ENTREGUE_SEM_REPARO` → sem transição ordinária | Fatos tardios e conflitos excepcionais são reconciliados com trilha auditável; não reabrir ou regredir automaticamente. |

A confirmação do pagamento e a transferência física não são uma transação atômica. Se a transferência ocorreu e o registro falhou, reconciliar manualmente, com auditoria e recuperação para frente. Reversão financeira posterior não desfaz o fato físico.

## 4. Regras comerciais, fechamento e pagamento

- Há uma única obrigação financeira consolidada por OS, vinculada aos valores e revisões autorizados. Uma obrigação pode ter novas tentativas após recusa confirmada, sem criar outra obrigação.
- Adicional pendente bloqueia a conclusão e a cobrança consolidada. Adicional aprovado deve ser executado e cobrado; adicional recusado não deve ser executado nem cobrado. A interface apresenta sua decisão sem criar estado global.
- O fechamento é arbitrado em transação local de Billing. Na mesma transação, revalidar compromissos e revisões esperados, confirmar ausência de adicionais pendentes e evidências operacionais correspondentes, aplicar o congelamento com `closureId` estável, criar a obrigação única e gravar a Outbox atomicamente.
- Toda mutação comercial ordinária de escopo ou valor verifica o congelamento dentro da transação de Billing. Se a mutação vencer, o fechamento retorna conflito e Atendimento reavalia guardas e evidências; se o fechamento vencer, a mutação ordinária é rejeitada. Pagamento e reconciliação da obrigação existente continuam permitidos.
- Mesmo antes do congelamento, decisão comercial ordinária incompatível com progresso físico confirmado é rejeitada com conflito explícito. O fato físico não é sobrescrito nem compensado automaticamente; uma alteração válida que prevalecer exige reavaliar todas as guardas.
- Retry do fechamento reutiliza o mesmo `closureId`, retorna o resultado persistido e não duplica obrigação. Após o congelamento confirmado, falhas técnicas são recuperadas para frente; não descongelar nem reabrir automaticamente a OS.
- Uma tentativa de pagamento pendente ou desconhecida não é recusa. Reconciliar a obrigação existente antes de nova tentativa; manter a entrega bloqueada até confirmação. Não há retry automático aprovado.
- Não existe fila durável central de operações por OS. As transações locais não formam atomicidade distribuída.

## 5. Sagas, causalidade e recuperação

- A Saga é orquestrada por módulo interno de Atendimento/OS, com checkpoints duráveis separados do estado global.
- Há um checkpoint para decisão humana, uma Saga de execução por orçamento aprovado e uma Saga de fechamento por OS. Os trabalhos do mesmo orçamento aprovado seguem juntos.
- Antes de trabalho físico, Execution reserva estoque atomicamente por unidade de trabalho e filial. Só liberar reserva comprovadamente não consumida após aborto definitivo; timeout ou resposta perdida não provam que pode ser liberada.
- Compensar apenas efeitos reversíveis quando seguro. Após reparo, consumo, pagamento ou entrega física, preservar os fatos e recuperar para frente. Não simular rollback nem emitir reembolso automático por falha técnica.
- Comandos e fatos carregam identidade estável, OS, filial, serviço proprietário, correlação/causalidade e compromisso quando aplicável. Versão do agregado, sequência publicada e versão do contrato são distintas.
- Duplicatas válidas são no-op. Fatos atrasados são avaliados por identidade, causalidade e estágio; lacuna de versão ou timestamp não prova perda. Não descartar silenciosamente fatos válidos; conflitos sem dependência demonstrada seguem reconciliação auditável.
- Outbox/Inbox simples, idempotência persistente e confirmação de consumo após commit devem proteger publicação e processamento local.
- Redrive e intervenção manual são auditáveis. Painel administrativo completo, engine genérico de Saga/replay, cancelamento excepcional, reabertura e estorno automático não integram o fluxo inicial.

## 6. Filiais, identidade e autorização

Há uma organização com múltiplas filiais e isolamento lógico. Clientes e veículos são globais; estoque é por filial; toda OS exige filial. Atendimento mantém filiais e vínculos de autorização. Cada serviço aplica autorização de filial em suas próprias leituras e comandos; o frontend não é fronteira de segurança.

A Lambda de autenticação e JWT da Fase 3 será reaproveitada. Atendimento é autoridade de contas, credenciais, perfis e vínculos; a Lambda valida credenciais por contrato interno autenticado e não acessa diretamente banco de negócio. O contrato exato da Lambda, claims, assinatura/rotação/revogação e identidade entre workloads permanecem detalhes técnicos pendentes.

## 7. Restrições de entrega e critérios de aceite

- O enunciado exige pelo menos três microsserviços independentes, cada um com repositório, infraestrutura e banco próprios, e ao menos um banco SQL e um NoSQL. O time mantém exatamente três serviços: Atendimento/OS, Billing e Diagnóstico/Execução. Cada serviço deve ter ownership de seus recursos, persistência, configurações, permissões, pipeline e deployment. A plataforma pode ser compartilhada por ambiente; não se infere a exigência de cluster, VPC, conta AWS ou instância física exclusiva. Essa interpretação do time deve ser justificada e não foi formalmente validada pela FIAP.
- Reaproveitar a SPA Angular e, onde compatíveis, Lambda, Terraform, EKS, API Gateway e New Relic da Fase 3. Manter repositórios, pipelines, artefatos, configurações, migrations e deploy independentes por serviço.
- Usar bancos novos e limpos, migrations próprias e dados fictícios. Todos os dados legados são descartáveis: não migrar histórico, credenciais, estoque ou processos ativos; fazer cutover coordenado, backup preventivo e desativar o legado somente com autorização explícita.
- Usar pelo menos um banco SQL e um NoSQL em serviços distintos. PostgreSQL para Atendimento/Billing e DynamoDB para Execution são preferências condicionadas; o time prefere instâncias PostgreSQL independentes, sujeitas à validação posterior. SQS Standard direto também permanece preferência condicionada.
- **Escopo interno desta entrega (alteração registrada em 01/01/2027):** Billing usa exclusivamente o simulador `MercadoPagoGateway` / `SimulatedMercadoPagoGateway`, mantendo o formato de resposta compatível com a API do Mercado Pago. Não haverá chamadas externas, credenciais reais nem checkout real. Esta decisão altera o plano interno e diverge do requisito acadêmico transcrito abaixo; não altera o enunciado oficial nem declara dispensa concedida pela FIAP. Ver [RFC-004](rfc/RFC-004-pagamentos-simulados-fase-4.md) e [ADR-012](adr/ADR-012-pagamentos-simulados-fase-4.md).
- Usar REST síncrono quando necessário e mensageria assíncrona para eventos e integração desacoplada. Cada serviço mantém autoridade sobre seus dados; nenhum serviço acessa diretamente o banco alheio. Contratos REST e de mensagens serão detalhados em F4-02.
- A Saga é orquestrada por módulo interno de Atendimento/OS conforme decisão do time. Compensar apenas efeitos reversíveis quando seguro; após reparo, consumo, pagamento ou entrega física, preservar os fatos e recuperar para frente. Não simular rollback de efeito irreversível.
- Cada microsserviço deve ter pipeline independente com build, testes automatizados, verificação de qualidade e deploy automatizado Kubernetes. A branch `main` deve ser protegida, exigir PR e checagens automáticas. Reaproveitar as ferramentas de monitoramento e observabilidade da Fase 3.
- Cada serviço deve executar testes unitários e ao menos um fluxo completo com BDD e alcançar cobertura mínima de 80%. Como critério adicional do time, comprovar 80% de linhas e ramos por serviço e exercitar falhas distribuídas relevantes: duplicidade/atraso, falha após commit, fechamento concorrente, pagamento desconhecido, filial não autorizada e recuperação após reinício.
- Contratos, schemas detalhados, algoritmo final de JWT, identidade entre workloads, topologia final das filas e validação operacional AWS continuam pendentes. A integração real e checkout do Mercado Pago estão fora do escopo interno desta entrega; SonarQube ou ferramenta equivalente deve participar do CI e a ferramenta BDD permanece escolha técnica.
- A validação operacional AWS continua adiada e não bloqueia contratos, código ou testes locais. F4-16 é gate antes de provisionamentos, deploys e evidências que dependam do ambiente. Testes locais, simuladores e manifests não comprovam deploy real. A entrega está prevista para 19/01/2027.
- O congelamento funcional está previsto para 11/01/2027; de 12/01 a 18/01 ficam estabilização, evidências e preparação da entrega.

## 8. Requisitos acadêmicos e entregáveis

Os requisitos abaixo pertencem ao enunciado oficial. As páginas 1 e 7 do PDF são capas; o desafio está nas páginas 2 a 6. Em caso de ambiguidade, prevalece o PDF oficial.

### Arquitetura e integração — páginas 2 a 4

- Implementar pelo menos três microsserviços independentes, cada qual com repositório, infraestrutura e banco próprios, usando ao menos um banco SQL e um NoSQL.
- Integrar Mercado Pago e atender um cenário de oficina com múltiplas filiais. OS Service, Billing Service e Execução/Produção são exemplos sugeridos, não fronteiras obrigatórias.
- Usar REST síncrono quando necessário e mensageria assíncrona para eventos e integração desacoplada. É proibido acessar diretamente o banco de outro serviço.
- Aplicar Saga Pattern ao fluxo transacional das ordens de serviço, com rollback/compensação em caso de falha. A equipe pode escolher orquestração ou coreografia e deve documentar e justificar a escolha no README.

### Qualidade, CI/CD e infraestrutura — páginas 4 e 5

- Executar testes unitários em todos os microsserviços, cobrir ao menos um fluxo completo com BDD, atingir cobertura mínima de 80% por serviço e integrar SonarQube ou ferramenta equivalente ao CI. A ferramenta BDD não é especificada.
- Manter pipeline independente por microsserviço, com build, testes automatizados, verificação de qualidade e deploy automatizado Kubernetes.
- Proteger a branch `main`, exigir PR e checagens automáticas. O enunciado não exige proteção de `develop`.
- Usar mensageria na orquestração ou coreografia e reaproveitar as ferramentas de monitoramento e observabilidade da Fase 3.

### Conteúdo de cada repositório — página 5

- Código-fonte, Dockerfile e manifestos Kubernetes.
- Pipeline CI/CD independente.
- Documentação da arquitetura do serviço.
- Swagger ou collection Postman atualizada.
- Evidências de cobertura dos testes no README, por prints ou links.

### Vídeo — página 5

- Publicar no YouTube ou Vimeo, como público ou não listado, com até 15 minutos.
- Demonstrar o fluxo completo da OS passando pelos microsserviços, a Saga Pattern e o tratamento de falhas.
- Demonstrar deploy automatizado de ao menos um microsserviço, com validação dos testes.
- Demonstrar monitoramento e rastreamento dos fluxos distribuídos.

### PDF final — página 6

- Nome e identificação dos participantes.
- Links dos repositórios e do vídeo.
- Diagrama geral com microsserviços, bancos e comunicação.
- Descrição da estratégia Saga.
- Justificativa da divisão dos microsserviços e das tecnologias utilizadas.

## Registros de arquitetura

- [RFC-003 — microsserviços da Fase 4](rfc/RFC-003-microsservicos-fase-4.md).
- [ADR-003 — fronteiras dos microsserviços](adr/ADR-003-fronteiras-microsservicos-fase-4.md).
- [ADR-004 — cobrança única por OS](adr/ADR-004-cobranca-unica-por-os.md).
- [ADR-005 — Saga orquestrada](adr/ADR-005-saga-orquestrada.md).
- [ADR-006 — coordenador em Atendimento/OS](adr/ADR-006-coordenador-no-atendimento-os.md).
- [ADR-007 — ciclo global e fechamento comercial](adr/ADR-007-ciclo-global-e-fechamento-comercial.md).
- [ADR-008 — Sagas e recuperação](adr/ADR-008-sagas-e-recuperacao.md).
- [ADR-009 — persistência, integração e pagamento](adr/ADR-009-persistencia-integracao-pagamento.md).
- [ADR-010 — identidade e isolamento por filial](adr/ADR-010-identidade-e-isolamento-filial.md).
