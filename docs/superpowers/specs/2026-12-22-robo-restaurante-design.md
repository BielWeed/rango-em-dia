# Rango em Dia, robô de delivery para restaurante: desenho (22/12/2026)

> **Situação: APROVADO pelo Gabriel em 22/12/2026, por voz**, a partir de um resumo falado, e confirmado depois: "Tá certo
> aí. Eu aprovo". Não se sabe se ele abriu as imagens: a primeira tela funcionando é comparada com a imagem e
> mostrada a ele, com espaço para mudar. Nome escolhido por ele: Rango em Dia, no lugar de "Food Flow" (§9).
> Palavras dele: `PEDIDO-DO-DONO.md`. Pesquisa e fontes: `docs/pesquisa-2026-12-22.md`.

## 0. Em uma página, para o Gabriel

**O aplicativo é só para delivery.** O cliente chama o restaurante no WhatsApp. O robô mostra o que está valendo naquela hora, monta a marmita, a pizza, o
sanduíche ou o pastel por números, pega endereço e pagamento e entrega o pedido pronto na tela da casa. A casa toca em
"Aceitar e mandar para a cozinha", e a cozinha recebe o pedido escrito, com cada troca em destaque.

- **Um aplicativo para qualquer casa.** A pessoa marca o que vende e já recebe tudo montado. Depois ajusta.
- **Mais de um cardápio, cada um no seu horário.** Marmita de dia, pizza à noite.
- **Bebida alcoólica é escolha da casa:** ela vende o que puser no cardápio, só cerveja, de tudo ou nada.
- **Roda no celular da casa, sem nuvem.** Dá para vender uma vez só, enquanto os concorrentes cobram por mês. A ativação
  também aceita códigos por meses, como nos outros três. A forma de cobrar é decisão do Gabriel, junto com o preço (§9).
- **Serve bem até uns 20 a 30 pedidos por hora** (estimativa; cai para uns 16 se todos personalizarem muito). Casa maior que
  isso no pico não é o nosso cliente.

## 1. Para quem e por quê

**Pedido dele:** um robô de pedidos "de marmita (...) prato pronto, pizza (...) o sanduíche com adicional e tudo mais",
"adaptativo", que serve "para restaurante, pizzaria, hamburgueria, pastelaria, tudo mais".

**Problema da casa pequena:** no pico, quem responde o WhatsApp é quem cozinha. "Sem cebola" se perde, o sabor sai
trocado, a mistura que acabou é vendida, o troco não bate, e "o que tem hoje?" chega dezenas de vezes.

**Metas**
1. Pedido completo e sem ambiguidade, com poucas mensagens.
2. Um leigo coloca a casa para funcionar no mesmo dia, a partir de um modelo pronto.
3. Trocar o cardápio do dia ou marcar "acabou" em um toque.
4. A cozinha entende o pedido sem abrir a conversa.

**Anti-metas: se acontecer, o produto falhou**
- Cobrar errado, ou mostrar um total e cobrar outro.
- Item entrar no pedido sem o cliente ter visto a opção.
- O robô responder sobre alergia.
- Mandar mensagem a quem não escreveu, ou disparar promoção.
- Dizer "pagamento confirmado" ou "pedido aceito" sem uma pessoa ter confirmado.
- Mexer em qualquer coisa dos outros três aplicativos.

**O produto é delivery** (decisão dele, 22/12). O atendimento no salão não faz parte dele, nem agora nem depois. Retirar no
balcão continua como opção que a casa liga ou não.

**Fora da primeira versão:** encomenda para outro dia ou com hora marcada, cupom e fidelidade, fotos, nota
fiscal, conferência automática de Pix, contagem de estoque, taxa por quilômetro, entender áudio ou texto livre.

## 2. Limites que mandam no desenho

| Limite | Consequência |
|---|---|
| Trava de 900 respostas por hora na casa toda (era 300; medido em 23/12), 240 por hora (decidido em 23/12: pedido grande passa de 120) e 20 por minuto em cada conversa; a última resposta avisa o cliente | Pedido simples em 9 a 12 respostas. Vários números numa resposta só |
| Espera de 2,5 a 6 s antes de cada resposta | O cliente pode mandar mais números antes de a resposta sair (§4.3) |
| O robô só responde a quem acabou de escrever | "Saiu para entrega" é um toque da casa, com a frase pronta |
| O WhatsApp nem sempre mostra o telefone do cliente ao aplicativo | O robô reconhece a conversa pelo nome, como nos outros três |
| Custo zero, sem servidor, distribuição por APK | Tudo no celular da casa |

## 3. Caminhos considerados

**Base do aplicativo**

| | O que é | Por que sim ou não |
|---|---|---|
| **A. Copiar a Adega e trocar o cardápio (escolhido)** | Projeto separado, a partir da Adega publicada | Aproveita o que já foi corrigido no WhatsApp, entrega, pagamento, clientes e atualização |
| B. Começar do zero | Tudo novo | Refaz meses de defeito já resolvido |
| C. Um aplicativo só para adega e restaurante | Um código com dois modos | O dono quer projetos separados; um erro derrubaria os dois |

**Cardápio que se adapta** (o dono escolheu o terceiro em 22/12)

| | Problema |
|---|---|
| Modo fechado por tipo | Trava quem vende duas coisas |
| Tudo em branco | O leigo desiste |
| **Modelos prontos que a casa ajusta** | Mais trabalho de construir e testar |

## 4. O cardápio

### 4.1 As peças

- **Cardápio** (Marmitas, Pizzas): tem horário e abre a casa. Um cardápio **acompanhante** (Bebidas, Sobremesas) não tem
  horário: vale enquanto algum principal valer. É obrigatório ter ao menos um principal.
- **Categoria:** agrupa itens. Pode vender "vários de uma vez" (§4.4). Com uma categoria só, o robô pula essa pergunta.
- **Item:** nome, descrição curta, **onde fica o preço** (no item, no tamanho ou nos sabores: um lugar só), "contém"
  (opcional, §5.5), dias em que vale, "acabou".
- **Etapa:** uma pergunta que o robô faz ao montar o item.
- **Opção:** uma resposta possível. Vem de uma **lista da casa**: "Feijão" existe uma vez e aparece em todas as marmitas.
  Marcar "acabou o feijão" tira de todas. A opção também tem **dias em que vale**: "feijoada, quarta e sábado" troca a
  mistura do dia sem ninguém mexer.

### 4.2 A etapa

| Campo | Significado |
|---|---|
| Pergunta | "Escolha até 3 acompanhamentos" |
| Tipo | **Tamanho**, **Sabores** (partes do mesmo item), **Escolha** (mistura, borda, ponto da carne, adicionais) |
| Mínimo e máximo | Mínimo zero = opcional, e aparece um número para "Nenhum". O limite pode mudar com o tamanho |
| Preço da opção | Zero ou acréscimo; pode mudar com o tamanho |

"Bacon em dobro" é uma opção própria, com o seu preço: repetir número não dobra nada.

**Regras**
1. Um item tem no máximo um Tamanho, e ele vem primeiro. No máximo uma etapa de Sabores.
2. **Conta do item** = preço principal + soma dos acréscimos. O preço principal vem de **um lugar só**: do item, do tamanho
   ou da **média** dos sabores naquele tamanho (ou do mais caro, se a casa escolher: regra 4). A tela não deixa preencher em dois lugares, para nunca cobrar duas vezes.
   Centavo quebrado da média é arredondado para baixo, a favor do cliente. Uma única função faz essa conta em todo lugar.
3. Item só aparece para o cliente quando o preço principal está preenchido em todos os tamanhos e sabores à venda.
4. Sabores: a casa define o máximo por tamanho e pode marcar sabor que "não mistura". A cobrança começa pela
   média. Desde 31/12/2026 a casa pode escolher "O mais caro" em cada produto (pedido do Gabriel); o robô diz a regra na
   lista de sabores e o preço antes de confirmar. Risco conhecido: vários Procons tratam essa cobrança como abuso (pesquisa, §5).
5. **Ingredientes que podem ser tirados** ficam no item ou na opção: a cebola é do bife acebolado e da calabresa, não da
   marmita nem da pizza. O robô só oferece tirar o que está no que o cliente escolheu. Tirar não muda o preço.
6. Se a etapa obrigatória ficar sem opções suficientes (acabou tudo), o item some do cardápio, e a casa vê o motivo.
7. Limites: 8 etapas por item, 20 opções por etapa (40 em Sabores, separados em grupos como Tradicionais e Especiais, com a
   numeração seguida), 30 linhas por pedido.

### 4.3 Uma escolha por vez

**Mudado em 22/12/2026, a pedido do dono, depois de testar no celular.** Onde cabe mais de uma escolha, o cliente manda um número
por vez e o robô vai somando:

- Cada resposta mostra no alto o que já entrou ("Montando: Marmita M", com ✓ em cada parte) e quantas ainda cabem.
- Os números não mudam enquanto a pergunta está aberta. O escolhido ganha ✓ na lista.
- "Pronto, pode seguir" aparece quando o mínimo foi atingido. Ao chegar no máximo, o robô segue sozinho.
- "Escolher de novo" limpa só aquela pergunta. Número repetido não soma nem tira: o robô avisa que já está na lista.
- Quem mandar vários números juntos continua sendo entendido, com as regras abaixo.
- **O dono do restaurante escolhe o jeito** (pedido do Gabriel em 22/12, 23:19): Casa > "Como o cliente escolhe". "Um por vez" é
  o padrão. Em "Tudo junto", a mensagem pede os números juntos, com exemplo, e a primeira resposta válida já fecha a pergunta.
- Ao reabrir uma pergunta, ou "Tirar ingrediente" no carrinho, o que já estava escolhido volta com ✓, nos dois jeitos.
- Quando a pergunta fecha sem o cliente dizer "Pronto", o número que já vinha a caminho não responde à próxima.

- Aceita `1 3 5`, `1,3,5`, `1, 3 e 5` e um número por linha.
- **Nunca adivinha.** `135` numa lista de 9 opções não vira 1, 3 e 5: o robô pede de novo, com o exemplo.
- Número repetido conta uma vez.
- Passou do máximo, faltou para o mínimo ou veio número fora da lista: nada é aproveitado, e o robô diz o motivo.
- `0` ou "Nenhum" junto com outros números não vale.
- **Números em balões separados** ("1", "3", "5"): nestas perguntas o robô espera de 5 a 6 segundos desde o primeiro balão e
  só então confere tudo junto, inclusive o mínimo. Se o último balão for `0`, vale o `0`.
- **Balão atrasado:** número que chega até 2 segundos depois da pergunta seguinte não responde a ela, porque ninguém leu
  tão rápido. O robô repete a pergunta. Assim, o "2" de um sabor nunca vira "borda de cheddar, + R$ 8".
- A lista sai inteira, sem páginas, numa mensagem só. Lista de escolha única tem páginas de 10.

### 4.3-A Dois jeitos de vender

- **Monte o seu** (marmita, macarrão, açaí, pizza): uma pergunta por etapa, na ordem.
- **Produto que já vem pronto** (hambúrguer, prato): uma pergunta só, "Como você quer?", com "Quero assim mesmo", "Colocar
  adicionais", "Colocar bebida do combo" e "Tirar ingrediente". Etapa obrigatória (ponto da carne) é perguntada antes.

O robô decide pelo que o produto tem: sem tamanho e sem sabores, com etapa paga opcional ou ingrediente que pode sair, é o segundo
jeito. Produto sem nada disso vai direto para o carrinho.

### 4.3-B "O que vai cadastrar?"

"Novo item" pergunta o tipo, e o produto já nasce com as perguntas certas e sem preço. A casa muda tudo depois.

| Grupo | Tipos |
|---|---|
| Já vem pronto | Só nome e preço · Com adicional e retirada |
| Monte o seu | Marmita · Macarrão · Açaí · Outro produto |
| Outros jeitos de vender | Pizza (metades e borda) · Combo · Por tamanho ou peso · Caixa ou cento |

O tamanho é de cada produto: acabar a marmita G não acaba o macarrão G. O ingrediente é da casa: acabar o arroz vale para todos.

### 4.4 Modelos prontos

Ao abrir pela primeira vez, a pessoa marca **tudo** o que vende. Cada modelo vem com etapas, nomes de exemplo e **preço
vazio**: item sem preço não aparece para o cliente, e a tela mostra o que falta preencher.

São 16 modelos (os 15 da lista fechada por ele em 22/12 e o macarrão, pedido por ele no mesmo dia), mostrados em quatro grupos para a tela continuar fácil de ler. O aplicativo só
vai para ele como pronto com a lista inteira.

| Grupo | Modelo | Montagem |
|---|---|---|
| Refeição | Marmita | Tamanho (P, M, G) → mistura (P e M 1, G até 2) → acompanhamentos (até 3) |
| | Macarrão | Tamanho (P, M, G) → massa → molho → ingredientes (até 4) → adicionais pagos (opcional, até 3) |
| | Prato pronto | Item com preço, sem etapas |
| | Espetinho e churrasco | Espetinhos: vários de uma vez. Carne por peso: tamanho (300 g, 500 g, 1 kg), cada um com o seu preço |
| | Sushi e comida japonesa | Combinado: item com o número de peças → adicionais (shoyu, gengibre, hashi). Peças avulsas por porção: vários de uma vez. Temaki: item → adicionais |
| Lanche | Pizza | Tamanho → sabores, com o preço aqui (broto 1, grande até 2) → borda (opcional) |
| | Hambúrguer e lanche | Adicionais (opcional, até 5). "Ponto da carne" vem pronto e desligado |
| | Pastel | Adicionais (opcional). O sabor é o item |
| | Esfirra | Categorias Abertas, Fechadas e Doces. O sabor é o item: vários de uma vez |
| | Cachorro-quente | Adicionais (opcional) e o que pode tirar |
| | Salgados | Unidade: vários de uma vez. Cento: tamanho (25, 50, 100), com o preço aqui → sabores |
| Doce e gelado | Açaí | Tamanho → acompanhamentos já no preço (até 3, o limite muda com o tamanho) → adicionais pagos (opcional, até 5) |
| | Sorvete | Tamanho (1, 2, 3 bolas), com o preço aqui → sabores → coberturas (opcional) |
| | Doces e bolos | Doces: vários de uma vez. Caixa: tamanho (4, 6, 12) → sabores. Bolo: fatia ou inteiro, como itens |
| Mais | Bebidas | Vários de uma vez. Nasce como cardápio acompanhante (§4.1) |
| | Outro | A casa monta com as mesmas peças |

Os números entre parênteses são ponto de partida. A casa muda tudo, inclusive se um cardápio abre a casa ou só acompanha. São
três passos: o que vende, os preços e depois horário, entrega e pagamento.

**Sabores não obriga o preço a ficar nos sabores.** Quando o preço está no tamanho (cento, caixa, sorvete), eles só dividem o item.

**Carne por peso** é vendida em pesos fechados, com preço certo. O robô não aceita "437 g": o total mostrado ao cliente nunca muda
depois da balança.

**Sem encomenda para outro dia.** Bolo de festa e cento de salgados saem no dia, dentro do horário do cardápio. Quem quer outra
data usa "Falar com a casa". Encomenda com data é a primeira candidata para depois da primeira versão.

#### Vários de uma vez

Uma categoria em que nenhum item tem etapas pode ligar "vários de uma vez". São sempre duas mensagens, qualquer que seja a
quantidade de sabores:

> **Esfirras abertas: escolha uma ou mais**
> 1 Carne, R$ 7,00
> 2 Queijo, R$ 7,50
> 3 Frango, R$ 7,00

Cliente: `1 2`

> **Quantas de cada, nesta ordem?**
> Carne, Queijo
> Exemplo: 3 2

Cliente: `3 2` → entram no carrinho 3 de carne e 2 de queijo, R$ 36,00, como linhas separadas. Com um só sabor, a pergunta é
"Quantas?". Quantidade a mais ou a menos que os sabores escolhidos, zero ou acima de 99: o robô pede de novo e não aproveita
nada. A regra dos balões separados (§4.3) vale nas duas mensagens; aqui a ordem conta e número repetido **é** aproveitado
("2 2" são duas de cada).

### 4.5 Horários

1. Cada cardápio principal tem, por dia da semana, um ou dois turnos com três horas: **aceita pedidos a partir de**,
   **entrega a partir de** e **aceita pedidos até**. Um toque copia para outros dias.
2. **O dia da casa vira às 6h da manhã**, em tudo: turno, dias em que vale, "só hoje" e caixa. O turno de sexta que vai até
   0h30 é todo de sexta. Nenhum turno passa das 6h.
3. Dois principais valendo juntos: o robô mostra os dois, e o pedido pode misturar. A entrega começa no mais tarde.
4. O **prazo** é um só para a casa (um de entrega, um de retirada). A previsão é a mais tarde entre "agora mais o prazo" e a
   hora em que a entrega começa. A mesma hora vale para retirar.
5. **Terminou o turno no meio do pedido:** o que já está no carrinho pode ser confirmado por mais 15 minutos. Item novo
   daquele cardápio não entra, e item que acabou sai. As bebidas do carrinho seguem a mesma regra.
6. Cardápio que ainda abre hoje aparece sem número: "Pizzas: hoje a partir das 18h". Com tudo fechado, o robô diz o que
   abre primeiro e quando, uma vez só, e fica quieto por até uma hora. **Quem tem pedido em andamento não cai nesse
   silêncio:** "Meu pedido" e "Falar com a casa" funcionam até o pedido ser entregue.
7. **Fechar agora**, da casa ou de um cardápio, manda em qualquer horário. A casa escolhe "só hoje" (até as 6h) ou "até eu
   abrir".
8. **Acabou** (item ou opção): "só hoje" (até as 6h) ou "até eu religar".
9. **Pausar pedidos** (30 min, 1 h, até eu voltar): quem está montando recebe o aviso ao confirmar, e o carrinho fica. O
   aviso diz a hora da volta ou, se o turno acabar antes, quando a casa abre de novo.

## 5. A conversa

### 5.1 Caminho

1. **Primeira vez:** boas-vindas, aviso de uma linha sobre os dados e o nome.
2. **Cliente conhecido:** `1 Fazer pedido · 2 Repetir o último · 3 Meu pedido · 4 Falar com a casa · 5 Apagar meus dados`.
3. Um cardápio principal valendo: o robô já lista os itens dele, com Bebidas e Sobremesas como últimos números. Dois ou
   mais valendo: pergunta qual. Categoria só aparece quando houver mais de uma.
4. Item e as etapas dele, uma mensagem por etapa.
5. **Carrinho:** mostra o item montado e o subtotal: `1 Fechar pedido · 2 Pedir mais · 3 Mudar quantidade · 4 Tirar um
   item · 5 Tirar ingrediente · 6 Repetir com mudança`. A 5 só aparece se algum item permitir, e a 6 se o
   último item tiver etapas. Por isso ficam no fim: os números de 1 a 4 nunca mudam e nenhum número é pulado.
   - **Tirar ingrediente:** se mais de um item permitir, o robô pergunta qual. A lista sempre termina com "Não tirar nada".
   - **Repetir com mudança:** copia o item e pergunta qual etapa mudar. Se mudar o tamanho, refaz só o que não cabe mais.
6. **Receber.** Cliente novo: `1 Entregar · 2 Retirar no local`, só com o que a casa liga. Cliente conhecido, numa pergunta
   só: "Igual à última vez? Rua Ipê, 45. Dinheiro." `1 Sim · 2 Mudar entrega · 3 Mudar pagamento`.
7. Bairro com a taxa, endereço e referência, quando for entrega. Depois de digitar, o cliente **confere**: `1 Está certo ·
   2 Corrigir o endereço · 3 Mudar o bairro` (a 3 só com mais de um bairro). "Igual à última vez" já vale como conferido.
8. **Pagamento:** Pix, cartão, dinheiro sem troco, dinheiro com troco.
9. **Resumo curto e total:** `1 Confirmar · 2 Escrever uma observação · 3 Mudar o pedido · 4 Mudar entrega ou pagamento`.
10. **Recebido:** "Recebemos seu pedido #12. A casa vai conferir." No Pix, a mesma mensagem leva a **chave, o nome de quem
    recebe e o pedido do comprovante**, como na Adega. Embaixo da chave: "Para copiar só a chave, mande *chave*." Com um
    pedido aberto no Pix, quem pede a chave recebe só ela na mensagem. Se ele monta outro pedido e já falta só confirmar,
    ou já escolheu Pix nele e voltou para mudar algo, a chave do novo só vem depois do "1", e a resposta ensina a
    pedir a do pedido aberto ("mande 0 e depois *chave*"), sem apontar para a confirmação dele, que pode ter uma chave
    já trocada; com o novo no cartão ou em dinheiro, vai a do aberto, com o número dele, e a pergunta de agora
    embaixo. Com o novo no Pix e guardado (ele voltou ao menu, ou a casa fechou, também com "Como vai pagar?" aberta),
    a chave sai com o número do aberto e "O pedido que você estava montando ainda não foi enviado." No fim, "NÃO É
    DOCUMENTO FISCAL".

Carrinho parado por 2 horas é esvaziado, e o próximo "oi" começa do menu.

`0` volta ao menu em qualquer lugar, como nos outros três, e o carrinho fica guardado. Toda escolha é por número. Só
nome, endereço, troco, quantidade e observação são digitados.

**Conta de respostas do robô, antes de 22/12 à noite** (uma marmita com três etapas; conferir o endereço soma 1, e cada escolha
mandada sozinha soma 1; refazer a conta com a conversa nova): cliente novo 12 (nome, lista, tamanho, mistura,
acompanhamentos, carrinho, receber, bairro, endereço, pagamento, resumo, recebido); cliente conhecido 9 (menu, lista, três
etapas, carrinho, igual à última vez, resumo, recebido); repetir pedido 5. Cada extra soma: tirar ingrediente 2, bebida 3,
troco 1. Uma pizza com ingrediente tirado, cerveja, troco e observação chega a 18 (telas 07). Com 300 respostas por
hora, são de 20 a 30 pedidos comuns, ou uns 16 se todos forem assim. Falta medir numa conversa real.

### 5.2 Exemplo: marmita

> **Montando: Marmita M**
> ✓ Frango grelhado
>
> **Escolha até 3 acompanhamentos**
> 1 Arroz
> 2 Feijão
> 3 Macarrão
> 4 Salada
> 5 Nenhum
>
> Mande um número por vez.
> 0 Menu principal

Cliente: `1`

> **Montando: Marmita M**
> ✓ Frango grelhado
> ✓ Arroz
>
> **Pode escolher mais 2 acompanhamentos**
> 1 Arroz ✓
> 2 Feijão
> 3 Macarrão
> 4 Salada
> 5 Pronto, pode seguir
> 6 Escolher de novo
>
> Mande um número por vez.
> 0 Menu principal

Cliente: `2`, depois `4` (chegou a 3, segue sozinho)

> **Marmita M, R$ 22,00**
> Frango grelhado. Arroz, feijão, salada.
>
> Subtotal: R$ 22,00
> 1 Fechar pedido
> 2 Pedir mais
> 3 Mudar quantidade
> 4 Tirar um item
> 5 Tirar ingrediente
> 6 Repetir com mudança
> 0 Menu principal

"Repetir com mudança" serve ao pedido do escritório: cada marmita é uma linha própria, com as suas trocas.

### 5.3 Exemplo: pizza

> **Pizza grande: escolha 1 ou 2 sabores**
> 1 Calabresa, R$ 48,00
> 2 Frango com catupiry, R$ 54,00
> 3 Portuguesa, R$ 56,00
>
> Dois sabores: o preço é a média dos dois.
> Mande um número por vez.

Cliente: `1`, depois `2` → "Pizza grande, metade calabresa e metade frango com catupiry, R$ 51,00".
Ao tirar ingrediente, a lista diz de qual metade: `1 Cebola, na calabresa`.

### 5.4 Bebida alcoólica: mais uma parte do cardápio

- **Decisão dele:** fica disponível, cada casa escolhe o que vende, e nenhuma tela avisa sobre bloqueio do número.
- **Como fica:** é um item como outro qualquer, sem passo extra para liberar. Quem não vende não cadastra; quem só vende
  cerveja cadastra cerveja. No cadastro do item há a chave **"Tem álcool (+18)"**, que aqui nasce **desligada**, porque a
  maioria dos itens é comida. A mesma chave existe na opção, para o chope que vem num combo. Opção criada com
  nome de bebida alcoólica ("Cerveja lata", "Chope") já nasce ligada, e a casa pode desligar.

**Idade** (decidido em 22/12: o dono delegou e disse "só se for no caso de bebida alcoólica"; não perguntar de novo)

1. Pedido sem álcool: o robô nunca pergunta a idade.
2. Na primeira bebida alcoólica escolhida, o robô pergunta, **uma vez por pedido**: `1 Tenho 18 anos ou mais · 2 Tenho menos
   de 18`. A pergunta vem antes de a bebida entrar no carrinho.
3. Respondeu 2: a bebida não entra, e o resto do pedido continua como estava, sem recomeçar. Se escolher outra bebida
   alcoólica no mesmo pedido, o robô diz que ela não pode entrar, sem perguntar de novo, e volta à lista.
4. Pedido com álcool chega à casa marcado **"CONFERIR DOCUMENTO NA ENTREGA"** (ou "NA RETIRADA"). Se o cliente tirar a
   bebida antes de confirmar, a marca sai junto.
5. "Repetir o último" com álcool passa pela mesma pergunta, porque é um pedido novo. Se a resposta for 2, ou se já passou
   do horário de vender álcool, só a bebida sai.

> **Para incluir a cerveja, confirme: você tem 18 anos ou mais?**
> 1 Tenho 18 anos ou mais
> 2 Tenho menos de 18
> 0 Menu principal

Os textos são adaptados da Adega, e o momento muda: lá a pergunta vem antes do cardápio. A resposta não prova a idade: quem
protege a casa é conferir o documento. O horário para parar de vender álcool, que a Adega tem, continua opcional em Casa.

### 5.5 Alergia e observação

- "Contém" é opcional por item (glúten, leite, ovo, amendoim, castanhas, soja, peixe, crustáceos) e aparece quando o
  cliente escolhe o item, com a frase "Tem alergia? Fale com a casa antes de pedir". Item sem preenchimento não diz
  nada: o robô nunca afirma "não contém".
- Mensagem com "alergia", "alérgico", "intolerante" ou "celíaco", em qualquer passo, chama uma pessoa, e o robô para
  naquela conversa. O carrinho fica guardado.
- A observação tem até 200 letras, vai em destaque para a casa e a cozinha, e não muda o preço.

### 5.6 O que muda no meio do caminho

Ao confirmar, tudo é conferido de novo de uma vez: casa aberta, turno (com os 15 minutos), item, opções, preço, taxa,
mínimo e pagamento. Se
algo mudou, o robô mostra o novo resumo e espera outro "1". Confirmar duas vezes não cria dois pedidos. Opção que
acabou: o robô diz qual e volta só naquela etapa. Se for mais de uma, resolve uma por vez e volta ao resumo, sem perguntar de
novo entrega nem pagamento.

## 6. A casa

### 6.1 Caminho do pedido

`Novo → Em preparo → Saiu para entrega (ou Pronto para retirar) → Entregue (ou Retirado)`. Cancelar vale até o fim, com
motivo. Pedido novo também pode ser **recusado**: a casa escolhe o motivo, e o cliente recebe a frase pronta.

- **Aceitar e mandar para a cozinha:** passa a "Em preparo" e abre o WhatsApp com o pedido escrito. A pessoa ainda toca
  em enviar. Casa que cozinha e atende sozinha desliga a cozinha, e o botão vira só "Aceitar".
- O alerta de pedido novo insiste até alguém abrir.
- **Prazo** em faixa, um para entrega e outro para retirada, com "+15" e "+30" até a próxima abertura.
- Avisar o cliente, mandar ao entregador e resumo do dia: iguais aos da Adega.

### 6.2 O que a cozinha recebe no WhatsApp

> **PEDIDO 12, ENTREGA, 12h05**
>
> **1x Marmita M**
> Bife acebolado
> Arroz, feijão, salada
> **SEM cebola**
>
> **1x Marmita G**
> Bife, frango grelhado
> Arroz, macarrão
>
> **OBS: mandar talher**

Sem nome completo, telefone, endereço ou preço. O contato pode ser uma pessoa ou um grupo. O leitor atual já ignora
grupos. Para uma pessoa, o cadastro da cozinha entra bloqueado para o robô, e a tela avisa se o nome não bater.

### 6.3 Telas

| Aba | O que tem |
|---|---|
| **Pedidos** | Robô e casa ligados, o que vale agora, "Pausar", "+15", fila com alertas, resumo do dia |
| **Cardápio** | Cardápios com horário, itens, preço, "Acabou" em um toque, lista da casa, montar item |
| **Clientes** | Igual aos outros três: bloquear, devolver ao robô, importar contatos |
| **Casa** | Horários, entrega e retirada, bairros, pagamento, cozinha, mensagens |

Mais Instalação (ativação, atualização, cópia de segurança) e "Testar o robô", que simula a conversa com o cardápio da
casa. O visual segue a família: claro, minimalista, com cor própria, **verde-oliva** (`#445C2B`), longe do cobre, do rosado e
do vinho dos outros três.

**Telas desenhadas** (`docs/design/2026-12-restaurante/`, arquivo editável `restaurante.figcraft`): 01 pedidos · 02 cardápio ·
03 o que sua casa vende · 04 montar item · 05 horários · 06 conversa da marmita (duas partes) · 07 conversa da pizza com
cerveja (três partes) · 08 pedido aberto · 09 o que a cozinha recebe · 10 sanduíche com adicional · 11 esfirras, vários de
uma vez. Se texto e tela
discordarem, vale este documento.

**Ainda sem desenho, seguem a Adega:** abas Clientes e Casa, passos 2 e 3 da primeira vez, Instalação, casa fechada e a
resposta "menos de 18". Mudança grande nelas volta para ele com a tela antes.

## 7. Como se constrói (decisões técnicas minhas)

**Vem da Adega:** leitura e envio no WhatsApp, freios, avisos, clientes, contatos, cópia de segurança, atualização,
ativação (inclusive teste de 7 dias e códigos por meses), bairros, dinheiro em centavos, limite para número novo.
**Sai:** casco, gelada ou natural, embalagem e contagem de estoque.

**Dados novos:** cardápio, turno, categoria, item, etapa, opção da lista da casa, opção na etapa, preço por tamanho, limite
por tamanho, dias em que vale, ingrediente retirável. O pedido guarda uma cópia congelada de cada escolha, com nome e
preço. Mudar o cardápio
depois não muda pedido antigo. O carrinho fica no estado da conversa.

**Orquestrador:** hoje a Adega guarda a pergunta que ainda não saiu quando chegam mensagens em rajada. As regras de balões de
§4.3 mudam esse trecho, que mexe em envio: tarefa própria, com revisão rigorosa.

**Motor:** um passo genérico de etapa no lugar de um passo por tipo de comida. A máquina de conversa e a conta do preço são
funções puras, testadas sem celular. Nenhum texto ou regra pode depender de "é pizza" ou "é marmita".

**Identidade:** outro identificador, chaves, canal de atualização e nome de banco. O pacote interno do código fica igual, para
trazer correções da Adega. A construção recusa as chaves dos outros três. Nada disso é criado antes da aprovação.

**Ordem**

| Fase | Entrega | Como se prova |
|---|---|---|
| 0 | Identidade separada | Instala ao lado dos outros sem tocar em nada deles |
| 1 | Cardápio, etapas, horários e conta | Testes puros, com casos de borda de cada regra de §4 |
| 2 | Conversa no "Testar o robô" | Os 15 modelos do começo ao fim, com contagem de mensagens |
| 3 | Telas e modelos prontos | Um leigo monta uma marmitaria sem ajuda |
| 4 | Pedido, cozinha, entrega e retirada | Pedido inteiro no emulador |
| 5 | Remover o que é de adega, cópia de segurança | Suíte inteira |
| 6 | Celular real, WhatsApp Business, número separado | Os riscos de §8 |

A fase 0 vem antes de qualquer trabalho em paralelo. A compilação usa a fila dividida entre as sessões.

## 8. Riscos

1. **Bloqueio do número.** Existe em todo robô deste tipo e cresce para quem vende álcool, que o WhatsApp não
   permite promover. O dono conhece o risco e decidiu manter disponível, sem aviso na tela. Número separado e só responder.
2. **Pico acima do limite.** Com um número por vez, cada pedido usa mais respostas (estimativa: de 15 a 20, falta medir). O teto
   geral de 300 por hora daria então de 15 a 20 pedidos por hora, e quando ele bate o robô para para todos os clientes. Medir a
   conversa nova e decidir o teto **antes** do primeiro restaurante de verdade.
3. **Cliente não entender "1 2 4".** Mostrar a conversa a três casas antes de vender.
4. **Cozinha que não olha o celular.** O contato pode ser um grupo, com mais gente vendo. Medir no piloto.
5. **Configuração difícil.** É o preço de servir a todos. Os modelos e a fase 3 respondem por isso.
6. **Preço errado.** Conta única, congelada no pedido e revisada com o rigor de dinheiro.
7. **Lei de alergênicos por estado.** Ceará, Paraíba e Tocantins já têm. O campo "contém" ajuda; cumprir é da casa.

## 9. O que é do Gabriel

1. **Nome: Rango em Dia**, escolhido por ele em 22/12, no lugar de "Food Flow", que já é marca registrada de outra empresa.
   Uma busca por radical no INPI, no mesmo dia, não achou "rango em dia" nem "rangoemdia". Isso não garante o registro.
   Existe o UaiRango, aplicativo de delivery de outra empresa: não imitar nome, ícone nem cor. O produto é um aplicativo, sem
   site: não precisa de domínio. O identificador interno é `com.robopedidos.app`, neutro, e não muda se o nome mudar.
2. **Preço e forma de cobrar** (uma vez ou por meses). Fica para depois do desenho. O sócio sugere entre R$ 597 e R$ 797.
3. **Este documento e as telas.**

## 10. Decido sozinho durante a construção

Nomes internos, divisão de arquivos, textos menores dentro do tom dos outros três, ordem dos botões, limites técnicos,
cor (com as telas aprovadas) e quais testes trazer. Tudo que mude o que o cliente ou a casa vê e não esteja aqui volta para ele.
