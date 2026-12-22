# De onde veio este código

Este projeto nasceu do Adega Flow 0.4.4, commit `85a3df2` de `Documents\adega-bot`, em 22/12/2026. O commit
"Base: codigo da Adega 0.4.4" guarda a cópia sem mudança: comparar com ele mostra tudo o que é do Food Flow.

**Ficou de fora de propósito:** documentos da Adega, automação do GitHub, ferramentas internas (`.zcode`, `.kiro`,
`.galeria-suporte`, `termux`, `scripts/painel`), `.env.example` e anotações de trabalho.

**Regras**
- O pacote do código continua `com.barberflow.app`, para trazer correções da Adega. O caminho é só de lá para cá.
- Este projeto nunca escreve em `adega-bot`, `barber-flow` ou `salao-app`, e nunca usa as chaves deles.
- Não há chave de venda, canal de atualização nem GitHub. Cada um depende do sim do Gabriel.
