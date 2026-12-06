# ADR-010 — Identidade e autorização por filial

- **Status:** Diretriz de ownership e isolamento aceita; detalhes de credenciais e identidade de workload pendentes.
- **Data:** 02/12/2026.
- **Escopo:** autoridade de identidade, reaproveitamento da Lambda e isolamento lógico entre filiais.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- **Regras funcionais:** [AutoFlow — regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).

## Contexto

D-07 escolheu Atendimento como autoridade de contas, credenciais e perfis globais, integrada à Lambda por contrato interno autenticado. D-12 definiu uma organização com múltiplas filiais e isolamento lógico. A Lambda, o backend e o API Gateway existentes serão reaproveitados, mas os mecanismos técnicos devem acompanhar os novos limites de serviço.

## Decisão

- Reaproveitar a Lambda de autenticação e JWT para a sessão de usuário. A Lambda obtém/valida a identidade por contrato interno autenticado com Atendimento; não acessa diretamente o banco de negócio.
- Atendimento mantém cadastro de filiais e vínculos de autorização. Clientes e veículos são globais; estoque e autorização operacional são escopados por filial; abertura de OS exige filial.
- Cada serviço aplica autorização por filial em suas próprias operações. Um serviço valida identidade e escopo conforme seu ownership; a interface Angular não substitui autorização de backend.
- Identidade de workload e contexto de filial são propagados nos comandos, fatos e consultas entre serviços, com correlação auditável.
- Assinatura e rotação de JWT, claims exatos, mecanismo entre workloads, propagação/revogação e política de indisponibilidade da fonte de identidade permanecem escolhas técnicas.

## Justificativa e alternativas

Atendimento como fonte de identidade evita duplicar autoridade sobre contas ou conceder à Lambda acesso direto a bases de negócio. Isolamento lógico por filial atende à organização única aprovada e mantém infraestrutura compartilhada.

| Alternativa | Resultado | Consequência |
|---|---|---|
| Lambda integra com Atendimento por contrato autenticado; serviços autorizam suas operações por filial | Aceita como arquitetura-alvo | Mantém ownership sem consulta direta ao banco; exige identidade entre workloads e autorização consistente. |
| Lambda consulta diretamente o banco de Atendimento ou de outro serviço | Rejeitada | Viola isolamento de dados e amplia permissões acopladas. |
| Infraestrutura exclusiva ou banco separado por filial | Não adotada | Não foi aprovada e adiciona recursos sem necessidade para a organização única com filiais. |

## Consequências e limites

- A decisão define autoridade e fronteiras, não o protocolo ou produto de identidade entre workloads.
- Os testes devem tentar leitura, comando, acesso a estoque e confirmação de entrega em filial não autorizada e comprovar negativa.
- Demonstração com ao menos duas filiais é necessária antes da entrega.
- Nenhuma validação operacional AWS ou de configurações externas foi executada.

## Rastreabilidade

Consolida D-07 e D-12 e preserva a diretriz de reaproveitamento da Lambda. As regras de filial, entrega e evidências estão em [requisitos-funcionais-fase-4.md](../requisitos-funcionais-fase-4.md).

## Referências

- [RFC-003 — análise e decisões da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [Regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).
- [ADR-003 — fronteiras dos microsserviços](ADR-003-fronteiras-microsservicos-fase-4.md).
- [Diagramas de autenticação e autorização por filial](../diagramas/fase-4/04-seguranca-e-operacao.md).
