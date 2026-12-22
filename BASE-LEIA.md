# De onde veio este código

Este projeto nasceu do Adega Flow 0.4.4, commit `85a3df2` de `Documents\adega-bot`, em 22/12/2026. O commit
"Base: codigo da Adega 0.4.4" guarda a cópia sem mudança: comparar com ele mostra tudo o que é do Rango em Dia.

**Ficou de fora de propósito:** documentos da Adega, automação do GitHub, ferramentas internas (`.zcode`, `.kiro`,
`.galeria-suporte`, `termux`, `scripts/painel`), `.env.example` e anotações de trabalho.

**Regras**
- O pacote do código continua `com.barberflow.app`, para trazer correções da Adega. O caminho é só de lá para cá.
- Este projeto nunca escreve em `adega-bot`, `barber-flow` ou `salao-app`, e nunca usa as chaves deles.
- Antes de criar o canal de atualização: escrever `docs/PUBLICAR-VERSAO.md` deste aplicativo (o teste do canal lê esse
  arquivo, e o da Adega não veio), pôr a chave pública em `scripts/canal-atualizacao.ps1` e fazer a construção conferir
  também o certificado que assina, para uma keystore copiada de outro aplicativo não passar.
- Não há chave de venda, canal de atualização nem GitHub. Cada um depende do sim do Gabriel.
