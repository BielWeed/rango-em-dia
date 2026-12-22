# Decisões em andamento (viram o documento de desenho)

## Aprovado pelo dono (22/12/2026)

- Um aplicativo só, que se adapta a restaurante, pizzaria, hamburgueria, pastelaria e outras casas.
- Modelos prontos (marmita, pizza, hambúrguer, pastel, prato pronto) que a casa ajusta.
- A mesma casa pode vender mais de um tipo, cada um no seu horário (marmita de dia, pizza à noite).
- O cliente escolhe sempre por número.

## Proposta minha para os horários (ainda não aprovada)

1. Cada **cardápio** (Marmitas, Pizzas, Bebidas) tem dias da semana e horário próprios, ou vale "sempre que a casa
   estiver aberta". A casa está aberta quando algum cardápio com horário está valendo.
2. **Dois valendo juntos:** o robô mostra os dois, e o mesmo pedido pode ter itens de ambos.
3. **Pedido começado perto do fim:** o que já está no carrinho pode ser confirmado até 15 minutos depois do fim. Item
   novo daquele cardápio não entra mais. A casa pode mudar os 15 minutos ou zerar.
4. **Pediu fora da hora:** o cardápio que ainda abre hoje aparece numa linha sem número: "Pizzas: hoje a partir das
   18h". Com tudo fechado, o robô diz o que abre primeiro e quando. Não anota encomenda na primeira versão.
5. **Passa da meia-noite:** o horário pertence ao dia em que abriu. Sexta, 18h às 2h, cobre a 1h de sábado.
6. **Dias diferentes:** cada dia tem o seu horário, com um atalho para copiar aos outros dias.
7. **Prato do dia:** dentro de um cardápio, cada item ou opção pode valer só em alguns dias (feijoada na quarta e no
   sábado). "Acabou" vale até a casa religar ou até o próximo dia de funcionamento.
