# ADR-003 — Fronteiras dos microsserviços da Fase 4

- **Status:** Aceita pelo time; implementação não iniciada nesta etapa.
- **Data:** 22/11/2026.
- **Escopo:** divisão em três serviços de negócio e distribuição de responsabilidades da alternativa A.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- **Regras funcionais:** [AutoFlow — regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).

## Contexto

A Fase 4 exige pelo menos três microsserviços independentes, com repositório, infraestrutura e banco próprios. O backend atual reúne atendimento, diagnóstico, orçamento, estoque, reparos e entrega numa aplicação e em transações locais. A divisão precisa estabelecer quem controla cada dado e operação antes de escolher mecanismos de integração.

A investigação comparou três serviços, quatro com Pagamentos separado e quatro com Estoque separado. O time escolheu aprofundar a alternativa A e, após revisar a distribuição de responsabilidades, confirmou concordância. Esta ADR registra essa aprovação com escopo delimitado; a RFC-003 e as ADRs-007 a 010 consolidam as decisões posteriores, com escolhas técnicas explicitamente condicionadas.

## Decisão

Adotar a alternativa A, com três serviços de negócio:

| Serviço | Responsabilidades aprovadas pelo time |
|---|---|
| Atendimento/OS | Clientes, veículos, abertura da OS, histórico global, acompanhamento e entrega |
| Orçamento/Cobrança | Orçamentos, versões, aprovação, valores aceitos e pagamentos |
| Diagnóstico/Execução | Diagnóstico, catálogo, preços de referência, peças, estoque e reparos |

O preço de referência do catálogo pertence a Diagnóstico/Execução; o valor aprovado pelo cliente pertence a Orçamento/Cobrança. A cobrança considera o valor autorizado, sem alteração silenciosa pelo preço corrente do catálogo. Regras de descontos, cancelamentos e composição dos complementos ainda precisam ser detalhadas.

O momento do pagamento já definido pelo time é após concluir o reparo e antes de entregar o veículo. Orçamento/Cobrança é responsável pelo resultado financeiro; Atendimento/OS é responsável pela entrega. A forma de transmitir e validar essa informação permanece pendente.

Cada serviço será responsável por suas operações e dados, sem acesso direto ao banco de outro serviço, conforme o requisito. Identificadores compartilhados, cópias necessárias a documentos e consultas compostas devem ser definidos por contratos posteriores.

Na decisão original, os nomes acima identificavam responsabilidades de negócio e não definiam nomes de repositórios ou recursos. A nomenclatura concreta dos repositórios foi confirmada posteriormente e está mapeada na [RFC-003](../rfc/RFC-003-microsservicos-fase-4.md), sem alterar as fronteiras desta ADR. O componente de autenticação existente não foi removido, incorporado a um desses serviços nem contado como um dos três serviços de negócio. D-07 define Atendimento como autoridade de contas, credenciais e perfis; a arquitetura aprovada está registrada na ADR-010.

## Justificativa

A decisão expressa do time é adotar a distribuição apresentada. A análise do código oferece os seguintes fundamentos técnicos:

- `CriarOrdemServicoUseCaseImpl` já reúne cliente, veículo e abertura da OS, sustentando a coesão de Atendimento/OS.
- `OrcamentoFactory` mantém snapshots de orçamento; concentrar versões e valores aceitos em Orçamento/Cobrança delimita a autoridade comercial.
- `IniciarServicoUseCaseImpl` e `BaixarEstoqueUseCaseImpl` combinam início de reparo e baixa de estoque; mantê-los em Diagnóstico/Execução permite preservar essa operação local, a validar com a persistência escolhida.
- `BaixarEstoqueUseCaseImpl` pode atualizar o preço operacional de peças ao iniciar o serviço. Separar valor aprovado e preço de referência evita usar indevidamente o preço corrente como base da cobrança futura.

Esses fundamentos são análise do repositório, não resultados de benchmark nem declaração de motivos adicionais atribuídos ao time.

## Alternativas consideradas

| Alternativa | Resultado nesta decisão | Consequência avaliada |
|---|---|---|
| A — Atendimento/OS, Orçamento/Cobrança, Diagnóstico/Execução com estoque | Aceita pelo time | Mantém orçamento e cobrança juntos; mantém estoque e início de reparo na mesma fronteira |
| B — separar Pagamentos em um quarto serviço | Não selecionada para a decomposição aprovada | Permitiria ciclo financeiro independente, mas acrescentaria banco, pipeline e contratos com Orçamento |
| C — separar Estoque em um quarto serviço | Não selecionada para a decomposição aprovada | Permitiria autonomia do estoque, mas distribuiria a operação de baixa/início do reparo |

Uma revisão futura das fronteiras exige nova decisão documentada, preservando esta ADR.

## Consequências positivas

- Cada conjunto de capacidades tem responsabilidade explícita, permitindo detalhar contratos e modelos sem dois serviços controlarem o mesmo registro de negócio.
- Estoque permanece junto da execução, reduzindo a quantidade de operações que precisam atravessar serviços na decomposição escolhida.
- Catálogo pode evoluir sem alterar silenciosamente valores já aceitos em orçamento.

## Consequências negativas

- A separação elimina transações locais que hoje abrangem diagnóstico, orçamento e estado da OS; integração e recuperação precisam ser redesenhadas.
- Acompanhamento global passa a depender de composição ou projeção de dados dos outros serviços.
- Orçamento/Cobrança concentra tanto aprovação comercial quanto integração financeira; mudanças nesses fluxos compartilham o mesmo serviço.
- Identidade e perfis continuam sendo dependências transversais que exigem solução sem consultas entre bancos.

## Limites e pendências

A aprovação original não escolheu SQL/NoSQL por serviço, broker, REST/eventos, Saga ou seu coordenador, mecanismo de autorização, infraestrutura física, ferramenta BDD ou estratégia de migração. Decisões posteriores foram consolidadas nas ADRs-004 a 010, com regras funcionais no [guia funcional oficial](../requisitos-funcionais-fase-4.md).

**Decisões posteriores:** a [ADR-004](ADR-004-cobranca-unica-por-os.md) mantém a decisão de cobrança consolidada; a [ADR-007](ADR-007-ciclo-global-e-fechamento-comercial.md) formaliza o ciclo global e o congelamento transacional local em Billing; as ADRs-008 a 010 consolidam Saga, preferências de integração e identidade. Esses registros complementam esta ADR e preservam o escopo original das fronteiras.

O catálogo global, a matriz de transições e as guardas aprovadas estão em [requisitos-funcionais-fase-4.md](../requisitos-funcionais-fase-4.md) e na ADR-007. D-02 foi encerrada funcionalmente; contratos, schemas e detalhes físicos são trabalho de implementação. A responsabilidade de Atendimento/OS pelo estado global não implicava hospedagem do orquestrador; essa localização foi decidida posteriormente na [ADR-006](ADR-006-coordenador-no-atendimento-os.md).

Esta ADR complementa os registros existentes com o desenho alvo dos serviços; não declara concluída a migração do monólito nem substitui automaticamente decisões de plataforma, segurança ou persistência. A implementação deve preservar os princípios internos de separação de camadas e explicitar futuras substituições de decisões quando necessárias.

## Validação e referências

Validação desta decisão: concordância expressa do time com a distribuição e referência recíproca com a RFC. Testes, implantação e integração dos serviços ainda não foram executados.

- [RFC-003 — análise e decisões complementares](../rfc/RFC-003-microsservicos-fase-4.md).
- [ADR-006 — hospedagem do coordenador em Atendimento/OS](ADR-006-coordenador-no-atendimento-os.md).
- [Arquitetura implementada atualmente](../architecture.md).
- [Diagramas de arquitetura e ownership da Fase 4](../diagramas/fase-4/01-arquitetura.md).
- [F4-01 — decisão de arquitetura no Trello](https://trello.com/c/dg5ozfVf).
