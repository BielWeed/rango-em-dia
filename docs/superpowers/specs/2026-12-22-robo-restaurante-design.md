# Robô de pedidos para restaurante: desenho (22/12/2026)

> **Situação: esperando a aprovação do Gabriel.** Nenhum código foi escrito. O nome do aplicativo está em aberto (§9).
> Palavras dele: `PEDIDO-DO-DONO.md`. Pesquisa e fontes: `docs/pesquisa-2026-12-22.md`.

## 0. Em uma página, para o Gabriel

O cliente chama o restaurante no WhatsApp. O robô mostra o que está valendo naquela hora, monta a marmita, a pizza, o
sanduíche ou o pastel por números, pega endereço e pagamento e entrega o pedido pronto na tela da casa. A casa toca em
"Aceitar e mandar para a cozinha", e a cozinha recebe o pedido escrito, com cada troca em destaque.

- **Um aplicativo para qualquer casa.** A pessoa marca o que vende e já recebe tudo montado. Depois ajusta.
- **Mais de um cardápio, cada um no seu horário.** Marmita de dia, pizza à noite.
- **Bebida alcoólica é escolha da casa:** ela vende o que puser no cardápio, só cerveja, de tudo ou nada.
- **Pago uma vez, roda no celular da casa, sem mensalidade nossa e sem nuvem.** Os concorrentes cobram por mês.
- **Serve bem até uns 25 a 30 pedidos por hora** (estimativa). Casa maior que isso no pico não é o nosso cliente.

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

**Fora da primeira versão:** mesa e garçom, impressora, encomenda com hora marcada, cupom e fidelidade, fotos, nota
fiscal, conferência automática de Pix, contagem de estoque, taxa por quilômetro, entender áudio ou texto livre.

## 2. Limites que mandam no desenho

| Limite | Consequência |
|---|---|
| Trava de 300 respostas por hora, 90 por hora e 20 por minuto em cada conversa (Adega 0.4.4) | Pedido em 10 a 12 respostas. Vários números numa resposta só |
| Espera de 2,5 a 6 s antes de cada resposta | O cliente pode mandar mais números antes de a resposta sair (§4.3) |
| O robô só responde a quem acabou de escrever | "Saiu para entrega" é um toque da casa, com a frase pronta |
| O WhatsApp não entrega o telefone do cliente ao aplicativo | O robô reconhece a conversa pelo nome, como nos outros três |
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
- **Categoria:** agrupa itens. Com uma categoria só, o robô pula essa pergunta.
- **Item:** nome, descrição curta, preço base (pode ser zero quando o preço vem do tamanho), "contém" (opcional, §5.5),
  dias em que vale, "acabou".
- **Etapa:** uma pergunta que o robô faz ao montar o item.
- **Opção:** uma resposta possível. Vem de uma **lista da casa**: "Feijão" existe uma vez e aparece em todas as marmitas.
  Marcar "acabou o feijão" tira de todas.

### 4.2 A etapa

| Campo | Significado |
|---|---|
| Pergunta | "Escolha até 3 acompanhamentos" |
| Tipo | **Tamanho**, **Sabores** (partes do mesmo item), **Escolha** (mistura, borda, ponto da carne, adicionais) |
| Mínimo e máximo | Mínimo zero = opcional, e aparece um número para "Nenhum". O limite pode mudar com o tamanho |
| Preço da opção | Zero ou acréscimo; pode mudar com o tamanho |
| Pode repetir | Permite "2x bacon". Vem desligado |

**Regras**
1. Um item tem no máximo um Tamanho, e ele vem primeiro. No máximo uma etapa de Sabores.
2. **Conta do item** = preço base + tamanho + **média** dos sabores + soma das outras opções. Centavo quebrado da média é
   arredondado para baixo, a favor do cliente. Uma única função faz essa conta em todo lugar.
3. Sabores: a casa define o máximo por tamanho e pode marcar sabor que "não mistura".
4. **Ingredientes que podem ser tirados** ficam no item ou, na pizza, em cada sabor. Tirar não muda o preço.
5. Se a etapa obrigatória ficar sem opções suficientes (acabou tudo), o item some do cardápio, e a casa vê o motivo.
6. Limites: 8 etapas por item, 20 opções por etapa, 30 linhas por pedido.

### 4.3 Resposta com vários números

- Aceita `1 3 5`, `1,3,5`, `1, 3 e 5` e um número por linha.
- **Nunca adivinha.** `135` numa lista de 9 opções não vira 1, 3 e 5: o robô pede de novo, com o exemplo.
- Número repetido conta uma vez, a não ser que a etapa permita repetir.
- Passou do máximo, faltou para o mínimo ou veio número fora da lista: nada é aproveitado, e o robô diz o motivo.
- `0` junto com outros números não vale.
- **Números em balões separados** ("1", "3", "5"): enquanto a resposta não saiu, os novos números se somam à mesma etapa.
  Eles nunca são usados na pergunta seguinte, que o cliente ainda não viu.
- Lista com vários números não tem páginas: sai inteira, até 20 linhas. Lista de escolha única tem páginas de 10.

### 4.4 Modelos prontos

Ao abrir pela primeira vez, a pessoa marca **tudo** o que vende. Cada modelo vem com etapas, nomes de exemplo e **preço
vazio**: item sem preço não aparece para o cliente, e a tela mostra o que falta preencher.

| Modelo | Etapas |
|---|---|
| Marmita | Tamanho (P, M, G) → mistura (P e M 1, G até 2) → acompanhamentos (até 3) |
| Prato pronto | Nenhuma |
| Pizza | Tamanho → sabores (broto 1, grande até 2) → borda (opcional) |
| Hambúrguer | Adicionais (opcional, até 5). O sanduíche é o item |
| Pastel | Adicionais (opcional). O sabor é o item |
| Bebidas e sobremesas | Nenhuma. Nascem como cardápio acompanhante (§4.1) |
| Em branco | A casa cria as etapas (açaí, esfiha, porção) |

Os números entre parênteses são ponto de partida. A casa muda tudo. São três passos: o que vende, os preços e depois
horário, entrega e pagamento.

### 4.5 Horários

1. Cada cardápio principal tem, por dia da semana, um ou dois turnos com três horas: **aceita pedidos a partir de**,
   **entrega a partir de** e **aceita pedidos até**. Um toque copia para outros dias.
2. O turno pode passar da meia-noite e pertence ao dia em que abriu.
3. Dois principais valendo juntos: o robô mostra os dois, e o pedido pode misturar. Vale o maior prazo.
4. Pedido feito antes da entrega começar mostra a previsão a partir dela: "chega a partir das 11h".
5. **Terminou o turno no meio do pedido:** o que já está no carrinho pode ser confirmado por mais 15 minutos. Item novo
   daquele cardápio não entra, e item que acabou sai.
6. Cardápio que ainda abre hoje aparece sem número: "Pizzas: hoje a partir das 18h". Com tudo fechado, o robô diz o que
   abre primeiro e quando, uma vez só, e fica quieto por até uma hora.
7. **Fechar agora**, da casa ou de um cardápio, manda em qualquer horário. A casa escolhe "só hoje" ou "até eu abrir".
8. **Acabou** (item ou opção): "só hoje" volta às 6h da manhã, a mesma virada do caixa; ou "até eu religar".
9. **Pausar pedidos** (30 min, 1 h, até eu voltar): quem está montando recebe o aviso ao confirmar, e o carrinho fica.

## 5. A conversa

### 5.1 Caminho

1. **Primeira vez:** boas-vindas, aviso de uma linha sobre os dados e o nome.
2. **Cliente conhecido:** `1 Fazer pedido · 2 Repetir o último · 3 Meu pedido · 4 Falar com a casa · 5 Apagar meus dados`.
3. Um cardápio principal valendo: o robô já lista os itens dele, com Bebidas e Sobremesas como últimos números. Dois ou
   mais valendo: pergunta qual. Categoria só aparece quando houver mais de uma.
4. Item e as etapas dele, uma mensagem por etapa.
5. **Carrinho:** mostra o item montado e o subtotal: `1 Fechar pedido · 2 Pedir mais · 3 Mudar quantidade · 4 Tirar um
   item · 5 Tirar ingrediente · 6 Repetir com mudança`. As duas últimas só aparecem quando servem ao último item, e por
   isso ficam no fim: os números de 1 a 4 nunca mudam e nenhum número é pulado.
6. **Receber:** `1 Entregar no último endereço · 2 Outro endereço · 3 Retirar na casa`. Só aparece o que a casa liga.
7. Bairro com a taxa, endereço e referência, quando for entrega.
8. **Pagamento:** Pix, cartão, dinheiro sem troco, dinheiro com troco.
9. **Resumo curto e total:** `1 Confirmar · 2 Escrever uma observação · 3 Mudar o pedido · 4 Mudar entrega ou pagamento`.
10. "Recebemos seu pedido #12. A casa vai conferir."

`0` volta ao menu em qualquer lugar, como nos outros três, e o carrinho fica guardado. Toda escolha é por número. Só nome, endereço, troco,
quantidade e observação são digitados.

**Conta de respostas do robô** (uma marmita com três etapas): cliente novo 12 (nome, lista, tamanho, mistura,
acompanhamentos, carrinho, receber, bairro, endereço, pagamento, resumo, recebido); cliente conhecido 10 (menu no lugar do
nome, sem bairro e endereço); repetir pedido 5. Tirar ingrediente ou pedir bebida soma de 2 a 3.
Falta medir numa conversa real.

### 5.2 Exemplo: marmita

> **Marmita M: escolha até 3 acompanhamentos**
> 1 Arroz
> 2 Feijão
> 3 Macarrão
> 4 Salada
> 5 Nenhum
>
> Responda os números juntos. Exemplo: 1 2 4
> 0 Menu principal

Cliente: `1 2 4`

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
> Exemplo: 1 3

Cliente: `1 2` → "Pizza grande, metade calabresa e metade frango com catupiry, R$ 51,00".
Ao tirar ingrediente, a lista diz de qual metade: `1 Cebola, na calabresa`.

### 5.4 Bebida alcoólica: mais uma parte do cardápio

- **Decisão dele:** fica disponível, cada casa escolhe o que vende, e nenhuma tela avisa sobre bloqueio do número.
- **Como fica:** é um item como outro qualquer, sem passo extra para liberar. Quem não vende não cadastra; quem só vende
  cerveja cadastra cerveja. No cadastro do item há a chave **"Tem álcool (+18)"**, que aqui nasce **desligada**, porque a
  maioria dos itens é comida. Se o nome parecer de bebida alcoólica, a tela sugere ligar.

**Idade** (decidido em 22/12: o dono delegou e disse "só se for no caso de bebida alcoólica"; não perguntar de novo)

1. Pedido sem álcool: o robô nunca pergunta a idade.
2. Na primeira bebida alcoólica escolhida, o robô pergunta, **uma vez por pedido**: `1 Tenho 18 anos ou mais · 2 Tenho menos
   de 18`. A pergunta vem antes de a bebida entrar no carrinho.
3. Respondeu 2: a bebida não entra, e o resto do pedido continua como estava, sem recomeçar. Se escolher outra bebida
   alcoólica no mesmo pedido, o robô diz que ela não pode entrar, sem perguntar de novo.
4. Pedido com álcool chega à casa marcado **"CONFERIR DOCUMENTO NA ENTREGA"** (ou "NA RETIRADA"). Se o cliente tirar a
   bebida antes de confirmar, a marca sai junto.
5. "Repetir o último" com álcool passa pela mesma pergunta, porque é um pedido novo.

> **Para incluir a cerveja, confirme: você tem 18 anos ou mais?**
> 1 Tenho 18 anos ou mais
> 2 Tenho menos de 18
> 0 Menu principal

Os textos vêm da Adega; o momento da pergunta, não: lá ela vem antes do cardápio. A resposta não prova a idade: quem
protege a casa é conferir o documento. O horário para parar de vender álcool, que a Adega tem, continua opcional em Casa.

### 5.5 Alergia e observação

- "Contém" é opcional por item (glúten, leite, ovo, amendoim, castanhas, soja, peixe, crustáceos) e aparece quando o
  cliente escolhe o item. Item sem preenchimento não diz nada: o robô nunca afirma "não contém".
- Mensagem com "alergia", "alérgico", "intolerante" ou "celíaco", em qualquer passo, chama uma pessoa, e o robô para
  naquela conversa. O carrinho fica guardado.
- A observação tem até 200 letras, vai em destaque para a casa e a cozinha, e não muda o preço.

### 5.6 O que muda no meio do caminho

Ao confirmar, tudo é conferido de novo de uma vez: casa aberta, turno, item, opções, preço, taxa, mínimo e pagamento. Se
algo mudou, o robô mostra o novo resumo e espera outro "1". Confirmar duas vezes não cria dois pedidos. Opção que
acabou: o robô diz qual e volta só naquela etapa.

## 6. A casa

### 6.1 Caminho do pedido

`Novo → Em preparo → Saiu para entrega (ou Pronto para retirar) → Entregue (ou Retirado)`. Cancelar vale até o fim, com
motivo.

- **Aceitar e mandar para a cozinha:** passa a "Em preparo" e abre o WhatsApp com a comanda pronta. A pessoa ainda toca
  em enviar. Casa que cozinha e atende sozinha desliga a cozinha, e o botão vira só "Aceitar".
- O alerta de pedido novo insiste até alguém abrir.
- **Prazo** em faixa, um para entrega e outro para retirada, com "+15" e "+30" até a próxima abertura.
- Avisar o cliente, mandar ao entregador e resumo do dia: iguais aos da Adega.

### 6.2 Comanda da cozinha

> **PEDIDO 12, ENTREGA, 12h05**
>
> **1x Marmita M**
> Frango grelhado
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
cerveja (duas partes) · 08 pedido aberto · 09 o que a cozinha recebe · 10 sanduíche com adicional. Se texto e tela
discordarem, vale este documento.

## 7. Como se constrói (decisões técnicas minhas)

**Vem da Adega:** leitura e envio no WhatsApp, freios, avisos, clientes, contatos, cópia de segurança, atualização,
ativação (inclusive teste de 7 dias e códigos por meses), bairros, dinheiro em centavos, limite para número novo.
**Sai:** casco, gelada ou natural, embalagem e contagem de estoque.

**Dados novos:** cardápio, turno, categoria, item, etapa, opção da lista da casa, opção na etapa, preço por tamanho, limite
por tamanho, ingrediente retirável. O pedido guarda uma cópia congelada de cada escolha, com nome e preço. Mudar o cardápio
depois não muda pedido antigo. O carrinho fica no estado da conversa.

**Motor:** um passo genérico de etapa no lugar de um passo por tipo de comida. A máquina de conversa e a conta do preço são
funções puras, testadas sem celular. Nenhum texto ou regra pode depender de "é pizza" ou "é marmita".

**Identidade:** outro identificador, chaves, canal de atualização e nome de banco. O pacote interno do código fica igual, para
trazer correções da Adega. A construção recusa as chaves dos outros três. Nada disso é criado antes da aprovação.

**Ordem**

| Fase | Entrega | Como se prova |
|---|---|---|
| 0 | Identidade separada | Instala ao lado dos outros sem tocar em nada deles |
| 1 | Cardápio, etapas, horários e conta | Testes puros, com casos de borda de cada regra de §4 |
| 2 | Conversa no "Testar o robô" | Marmita, pizza, hambúrguer e pastel do começo ao fim, com contagem de mensagens |
| 3 | Telas e modelos prontos | Um leigo monta uma marmitaria sem ajuda |
| 4 | Pedido, cozinha, entrega e retirada | Pedido inteiro no emulador |
| 5 | Remover o que é de adega, cópia de segurança | Suíte inteira |
| 6 | Celular real, WhatsApp Business, número separado | Os riscos de §8 |

A fase 0 vem antes de qualquer trabalho em paralelo. A compilação usa a fila dividida entre as sessões.

## 8. Riscos

1. **Bloqueio do número.** Existe em todo robô deste tipo e cresce para quem vende álcool, que o WhatsApp não
   permite promover. O dono conhece o risco e decidiu manter disponível, sem aviso na tela. Número separado e só responder.
2. **Pico acima do limite.** Medir as mensagens na fase 2. Se passar de 12, enxugar antes das telas.
3. **Cliente não entender "1 2 4".** Mostrar a conversa a três casas antes de vender.
4. **Cozinha que não olha o celular.** Se o piloto mostrar isso, a impressora sobe de prioridade.
5. **Configuração difícil.** É o preço de servir a todos. Os modelos e a fase 3 respondem por isso.
6. **Preço errado.** Conta única, congelada no pedido e revisada com o rigor de dinheiro.
7. **Lei de alergênicos por estado.** Ceará, Paraíba e Tocantins já têm. O campo "contém" ajuda; cumprir é da casa.

## 9. O que é do Gabriel

1. **Nome.** Recomendação: **Fogão Flow**. Reserva: **Restaurante em Dia**.
2. **Preço de venda.** Fica para depois do desenho. O sócio sugere entre R$ 597 e R$ 797.
3. **Este documento e as telas.**

## 10. Decido sozinho durante a construção

Nomes internos, divisão de arquivos, textos menores dentro do tom dos outros três, ordem dos botões, limites técnicos,
cor (com as telas aprovadas) e quais testes trazer. Tudo que mude o que o cliente ou a casa vê e não esteja aqui volta para ele.
