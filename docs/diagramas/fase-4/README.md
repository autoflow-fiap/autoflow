# Diagramas oficiais — arquitetura-alvo aprovada da Fase 4

## Estado documental

Este conjunto representa a arquitetura-alvo da Fase 4, derivada de decisões aprovadas e preferências explicitamente condicionadas. O PR #130 foi integrado à `develop`, mas não comprova aderência aos contratos nem implantação. `autoflow` mantém Atendimento/OS, o coordenador interno da Saga e Angular; `autoflow-billing` mantém Orçamento/Cobrança; `autoflow-execucao` mantém Diagnóstico/Estoque/Execução; `autoflow-ordemservico` fica fora da arquitetura ativa, com histórico preservado. O mapa está em [01 — Arquitetura](01-arquitetura.md) e na [ADR-011](../../adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md).

- **Fase 3 — baseline existente:** os diagramas já presentes nos quatro repositórios originais permanecem preservados como registros históricos da aplicação, configuração e processos da Fase 3. O inventário abaixo identifica esses documentos sem substituí-los.
- **Fase 4 — arquitetura-alvo aprovada:** os diagramas canônicos deste diretório descrevem limites, fluxos e diretrizes aprovadas, sem antecipar endpoints, payloads, schemas ou topologia de filas.
- **Arquitetura efetivamente implementada:** será documentada como *as built* após a estabilização, em F4-12, a partir do código, contratos e evidências finais.

Os contratos-alvo REST, comandos, fatos, eventos e schemas estão versionados em [contracts/fase-4](../../contracts/fase-4/README.md). Os nomes nos diagramas indicam fluxos conceituais e não atestam o wire format implementado; a compatibilidade entre contratos e código segue como trabalho técnico de F4-02. Nenhum arquivo depende de `ai-assets`; os documentos versionáveis do `autoflow` e as ADRs vinculadas contêm o contexto necessário.

## Índice da Fase 4

| Documento | Conteúdo |
|---|---|
| [01 — Arquitetura](01-arquitetura.md) | C4 contexto e containers, infraestrutura AWS proposta, repositórios e ownership. |
| [02 — Fluxos funcionais](02-fluxos-funcionais.md) | Dez estados globais, fluxo principal da OS, recusa sem reparo e adicionais. |
| [03 — Sagas e consistência](03-sagas-e-consistencia.md) | Publicação de orçamento, execução por orçamento, fechamento por OS, compensação, recuperação para frente e concorrência comercial. |
| [04 — Segurança e operação](04-seguranca-e-operacao.md) | Autenticação Lambda/JWT, autorização lógica por filial e CI/CD independente por serviço. |

### Legenda visual

- `-->` comunicação REST síncrona ou relação de dependência explicitamente indicada.
- `-.->` comando assíncrono ou sinal conceitual de observabilidade, conforme o rótulo.
- `==>` fato/evento confirmado assíncrono.
- Em sequências, `->>` é chamada síncrona, `-)` é comando assíncrono e `--)` é fato confirmado assíncrono; `-->>` representa uma resposta síncrona.
- Cilindros são bancos próprios dos serviços e aparecem fora do limite do EKS quando gerenciados pela plataforma.
- Recursos e dependências compartilhados têm rótulo de plataforma compartilhada; recursos de dados e entregas exclusivos estão agrupados por serviço.
- Integrações externas aparecem fora do sistema AutoFlow.

Os conectores assíncronos mostram relações lógicas, não uma topologia de filas. SQS Standard direto é a preferência inicial condicionada; quantidade, roteamento e configuração física de filas não foram definidos. SNS não é componente aprovado.

## Preferências condicionadas e limites

- PostgreSQL para Atendimento/OS e Billing; DynamoDB para Execution.
- SQS Standard direto como preferência inicial, sujeito a detalhamento e validação operacional AWS.
- Billing usa exclusivamente o simulador Mercado Pago nesta entrega. O adaptador preserva o formato de resposta, sem chamadas externas, checkout real ou credenciais reais; ver [RFC-004](../../rfc/RFC-004-pagamentos-simulados-fase-4.md) e [ADR-012](../../adr/ADR-012-pagamentos-simulados-fase-4.md).
- Reaproveitamento da SPA Angular, Lambda, API Gateway, EKS, Terraform e observabilidade da Fase 3, conforme compatibilidade.
- Validação AWS, disponibilidade, permissões, custo e operação permanecem adiados. A presença de um recurso no desenho conceitual não afirma que esteja criado ou ativo.
- Não há acesso a banco alheio, fila durável central por OS, transação distribuída de fechamento nem estado global de pagamento, falha técnica, estoque ou adicional pendente.

## Baseline visual preservada da Fase 3

Os arquivos abaixo já continham diagramas Mermaid no workspace. Seus diagramas permanecem em seus documentos de origem como baseline documental da Fase 3; esta lista não os promove à arquitetura-alvo nem comprova que toda configuração tenha sido implantada.

| Repositório | Documentos existentes com diagramas |
|---|---|
| `autoflow` | `docs/rfc/RFC-001-migracao-clean-architecture.md`; `docs/rfc/RFC-002-kubernetes-terraform.md`; `docs/diagramas-sequencia/fluxo_principal.md`; o diagrama do README. |
| `autoflow-db` | `docs/diagrama-er.md`; `docs/RFC-001.md`. |
| `autoflow-infra` | `README.md`; `docs/pipeline-orchestrator-architecture.md`; `docs/api-gateway/arquitetura.md`; `docs/api-gateway/rfc-api-gateway.md`; `docs/newrelic/rfc-002-new-relic-observabilidade.md`. |
| `autoflow-lambda` | `docs/rfc/RFC-001-autenticacao-serverless-jwt.md`; o diagrama do README. |

## Referências normativas

- [Regras funcionais da Fase 4](../../requisitos-funcionais-fase-4.md).
- [RFC-003 — arquitetura e integração da Fase 4](../../rfc/RFC-003-microsservicos-fase-4.md).
- [ADR-011 — mapeamento dos repositórios ativos da Fase 4](../../adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md).
- [ADR-003 — fronteiras](../../adr/ADR-003-fronteiras-microsservicos-fase-4.md), [ADR-004 — cobrança](../../adr/ADR-004-cobranca-unica-por-os.md), [ADR-005 — Saga orquestrada](../../adr/ADR-005-saga-orquestrada.md), [ADR-006 — módulo em Atendimento](../../adr/ADR-006-coordenador-no-atendimento-os.md), [ADR-007 — ciclo e fechamento](../../adr/ADR-007-ciclo-global-e-fechamento-comercial.md), [ADR-008 — recuperação](../../adr/ADR-008-sagas-e-recuperacao.md), [ADR-009 — persistência e integração](../../adr/ADR-009-persistencia-integracao-pagamento.md) e [ADR-010 — identidade e filial](../../adr/ADR-010-identidade-e-isolamento-filial.md).
- [Baseline de arquitetura da Fase 3](../../architecture.md).
