# Contratos de integração — Fase 4

**Estado:** contratos-alvo F4-02 versionados em `develop`; descrevem a arquitetura aprovada e não afirmam implementação ou implantação. As divergências observadas entre os contratos e o código ativo permanecem trabalho técnico de compatibilização em F4-02.

## Autoridade e relação com implementação

O [guia funcional](../../requisitos-funcionais-fase-4.md) é a autoridade para regras de negócio. As fronteiras e decisões arquiteturais estão na [RFC-003](../../rfc/RFC-003-microsservicos-fase-4.md), nas ADRs [001](../../adr/ADR-001-sequencia-migracao-clean-architecture.md), [002](../../adr/ADR-002-adocao-kubernetes-terraform.md), [003](../../adr/ADR-003-fronteiras-microsservicos-fase-4.md), [004](../../adr/ADR-004-cobranca-unica-por-os.md), [005](../../adr/ADR-005-saga-orquestrada.md), [006](../../adr/ADR-006-coordenador-no-atendimento-os.md), [007](../../adr/ADR-007-ciclo-global-e-fechamento-comercial.md), [008](../../adr/ADR-008-sagas-e-recuperacao.md), [009](../../adr/ADR-009-persistencia-integracao-pagamento.md), [010](../../adr/ADR-010-identidade-e-isolamento-filial.md) e [011](../../adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md), além dos [diagramas oficiais da Fase 4](../../diagramas/fase-4/README.md). Esta pasta detalha contratos técnicos sem duplicar essas fontes; as decisões funcionais U-01–U-26 e arquiteturais D-01–D-13 permanecem no guia funcional.

O mapeamento dos repositórios ativos está na [ADR-011](../../adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md). A compatibilidade destes contratos-alvo com `develop` de Atendimento/OS, Billing e Execution continua pendente; o trabalho técnico de F4-02 não altera as regras funcionais nem presume integração ponta a ponta.

Os contratos desta pasta são o alvo técnico para os adapters dos três serviços ativos. O alinhamento deve reaproveitar Outbox/Inbox, checkpoints e casos de uso existentes. Isso não altera os schemas-alvo nem as regras funcionais.

## Artefatos

- [`openapi/`](openapi/) — OpenAPI por autoridade: Atendimento, Billing, Execution e Lambda; componentes HTTP comuns em `shared.yaml`.
- [`schemas/messages.schema.json`](schemas/messages.schema.json) — envelope e schemas de comandos e eventos com chaves em português.
- [`examples/messages.json`](examples/messages.json) — um exemplo válido por mensagem assíncrona.
- [`examples/invalid-messages.json`](examples/invalid-messages.json) — exemplos inválidos para verificar rejeição de payload/versão.
- [`integration-matrix.md`](integration-matrix.md) — produtores, consumidores, ownership, gatilhos, guardas e falhas.
- [`messaging-and-sagas.md`](messaging-and-sagas.md) — semântica, topologia lógica, recuperação e contratos das Sagas.
- [`scenarios/first-vertical-flow.feature`](scenarios/first-vertical-flow.feature) — cenários Gherkin iniciais.

Os arquivos OpenAPI e JSON Schema nesta pasta são a única fonte dos contratos F4-02. `docs/openapi/autoflow-api.json` e sua coleção Postman permanecem referências da API implementada na Fase 3; não descrevem os serviços Fase 4.

## Convenções comuns

- `osId`, `branchId`, `quoteId`, `commitmentId`, `closureId`, `obligationId` e IDs equivalentes são UUIDs opacos de negócio; número legível da OS é apenas apresentação.
- `X-Branch-Id` transporta contexto, não autoridade. O serviço dono valida a associação entre identidade, OS e filial em toda operação. Clientes/veículos continuam globais; estoque e autorização operacional são segregados por filial.
- Rotas de usuário reaproveitam `Authorization: Bearer <JWT>` da Fase 3. Cada serviço valida a identidade e autorização de sua operação. Algoritmo, claims, rotação/revogação e propagação final não são definidos aqui.
- Operações entre workloads exigem identidade autenticada de workload separada da identidade humana. O contrato marca esse requisito, mas não fixa protocolo, header, claims ou produto.
- Escritas HTTP aceitam `Idempotency-Key` estável. Comandos usam `messageId`/chave de negócio estáveis; eventos têm `messageId` imutável. Repetir a mesma identidade e conteúdo devolve o resultado persistido; reutilizar a chave com conteúdo diferente é conflito.
- Erros HTTP usam `application/problem+json`. Timeout, conexão interrompida ou resposta 5xx após uma escrita podem deixar resultado desconhecido: reconciliar pelo ID estável no serviço proprietário e repetir somente com a mesma identidade.
- O envelope diferencia `schemaVersion` (versão do contrato), `aggregateVersion` (versão do agregado do produtor) e `publicationSequence` (sequência Outbox por agregado). `occurredAt` serve à auditoria; não ordena mensagens.

## Decisões ainda pendentes

1. Identidade de workload entre Lambda, Atendimento, Billing e Execution: a ADR-010 exige chamada autenticada, mas não seleciona mecanismo. Alternativas: mTLS com certificado por workload; ou OAuth 2.0 Client Credentials com credencial curta por workload. Recomendação para aprovação: mTLS se o caminho de rede permitir identidade verificável até cada serviço; caso contrário, credencial de workload curta, rotacionável e com audiência/escopo por serviço. Impacto: configurações de gateway/rede, emissão/rotação e adapters HTTP; não altera schemas ou dados.
2. JWT de usuário: alternativas são carregar no token sujeito, perfil e filiais autorizadas (menos chamadas, autorização possivelmente desatualizada até expirar) ou carregar sujeito estável e consultar/validar escopo no owner (mais atual, com dependência síncrona de identidade). Recomendação para aprovação: identidade assinada com validade curta e escopo de filial validado no serviço proprietário para cada operação. Impacto: formato/expiração do token e caminho de validação; não muda os contratos de negócio. Algoritmo, claims e revogação continuam sem escolha.
3. Produto/API Mercado Pago e interação de checkout: alternativas de negócio são fluxo hospedado com ação apresentada ao usuário ou autorização iniciada com credencial tokenizada; a API concreta e a forma de checkout continuam pendentes. Recomendação para aprovação: avaliar primeiro a preferência condicionada Checkout Pro Orders registrada na RFC-003, comprovando idempotência e reconciliação. Impacto: pode exigir complemento pequeno para a ação de checkout da SPA; não altera obrigação única, IDs das tentativas, estados financeiros ou guarda de entrega.

Não foi criada ADR-011: esta baseline detalha mecanismos subordinados a RFC-003/ADRs existentes e explicita pendências, sem registrar nova decisão arquitetural aprovada.

## Cobertura de decisões aprovadas

O fluxo, a matriz e os cenários preservam U-01–U-26 e D-01–D-13 do guia funcional: três owners e dez estados globais; obrigação única e decisões por revisão; checkpoints de publicação/decisão, execução por compromisso e fechamento por OS; consulta financeira antes de entrega; recuperação para frente; filiais e identidade; SQS Standard direto como preferência condicionada; Outbox/Inbox e idempotência. Não se criam estado global de pagamento/adicional/falha, fila central por OS, transação distribuída ou engine de Saga.

## Compatibilidade e próximos passos

Os campos externos de `POST /auth/login` preservam `cpfCnpj` e `senha`, e o resultado preserva `token`, `tokenType` e `expiresIn` da coleção Fase 3. Os contratos novos de negócio não expõem entidades JPA, tabelas, documentos DynamoDB ou IDs de persistência.

Antes de iniciar implementação, os responsáveis podem dividir os contratos por serviço a partir dos arquivos desta pasta. O primeiro corte implementável é: abertura → diagnóstico → orçamento principal → aprovação → reserva → início/consumo/conclusão → fechamento → pagamento → entrega. A publicação da SPA e a validação operacional da mensageria continuam nos respectivos cards, inclusive F4-16.
