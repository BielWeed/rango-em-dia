package com.barberflow.app.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomLojaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.Andamento
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.Contem
import com.barberflow.app.cardapio.Escolhas
import com.barberflow.app.cardapio.Etapa
import com.barberflow.app.cardapio.Ingrediente
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.Limite
import com.barberflow.app.cardapio.LinhaDoCarrinho
import com.barberflow.app.cardapio.Montagem
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.OpcaoDaCasa
import com.barberflow.app.cardapio.OpcaoDaEtapa
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Situacao
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.montarLinha
import com.barberflow.app.cardapio.reexibir
import com.barberflow.app.cardapio.situacao
import com.barberflow.app.cardapio.textoDosDias
import com.barberflow.app.casaNoMeioDaTarde
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

private const val W320 = "w320dp-h640dp-xhdpi"
private const val W360 = "w360dp-h740dp-xhdpi"

/** MEDIÇÃO, não entra no aplicativo: abre cada tela e imprime todo texto com reticências, linha cortada ou palavra partida. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = W320)
class VarreduraDeCortesTest : ShellHarness() {
    override val semAnimacao = true
    private val agora = System.currentTimeMillis()
    private var onde = ""
    private val vistos = mutableSetOf<String>()

    @Before
    fun dados() = runBlocking<Unit> {
        val loja = RoomStoreRepository(db)
        val casa = RoomCasaRepository(db)
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        // Fuso fixado às 15h para a hora em que o teste roda nunca cair antes da virada das 6h nem fora dos turnos.
        db.casaNoMeioDaTarde(agora)

        loja.saveNeighborhood(
            Neighborhood(
                id = "b1",
                name = "Jardim das Laranjeiras Norte",
                deliveryFeeCents = 1_000L,
                sortOrder = 1,
            ),
        )
        loja.saveSettings(
            StoreSettings(
                storeName = "Marmitaria Sabor da Vila",
                isOpen = true,
                minOrderCents = 2_500L,
                estimatedDeliveryMinMinutes = 35,
                estimatedDeliveryMaxMinutes = 55,
                acceptPix = true,
                acceptCardOnDelivery = true,
                acceptCash = true,
                pixKey = "marmitaria@teste.com",
                pixHolderName = "Marmitaria Sabor da Vila",
                cityDeliveryFeeCents = 1_500L,
                alcoholCutoffEnabled = true,
                alcoholStartMinute = 480,
                alcoholEndMinute = 1380,
            ),
        )
        casa.mudarCasa {
            it.copy(
                entregaAtiva = true,
                retiradaAtiva = true,
                retiradaMinMinutes = 20,
                retiradaMaxMinutes = 30,
                enderecoDaCasa = "Rua das Acácias, 450, Jardim das Laranjeiras Norte",
                umPorVez = true,
                mandarParaCozinha = true,
                telefoneDaCozinha = "34 99999-0099",
            )
        }

        val salvo = casa.mudar { _, _ -> cardapioDeMedicao() to turnosDeMedicao() }
        if (salvo !is ResultadoDaMudanca.Gravada) println("VARRE|CARDAPIO RECUSADO|$salvo")

        for ((id, nome, fone) in listOf(
            Triple("ana", "Ana Paula Ferreira", "34999990001"),
            Triple("bruno", "Bruno Oliveira Santos", "34999990002"),
            Triple("carla", "Carla Mendes Rodrigues", "34999990003"),
        )) {
            db.dao().saveClient(
                ClientEntity(
                    id = id,
                    name = nome,
                    phone = fone,
                    nameConfirmed = true,
                    age18ConfirmedAt = agora,
                    lgpdNoticeShownAt = agora,
                    createdAt = agora,
                ),
            )
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = conversaDe(id),
                    displayLabel = nome,
                    clientId = id,
                    paused = false,
                    lastSeenAt = agora - 300_000L,
                    detectedPhone = fone,
                ),
            )
        }

        // Pedido 1 (entregue): 1× Pizza Família (R$ 189,90) + 10× Pizza Grande c/ borda (R$ 720,00) + 20× Marmita G (R$ 560,00) + R$ 10,00 entrega = R$ 1.479,90.
        pedido(
            chave = "o1",
            cliente = "ana",
            quando = agora - 900_000L,
            endereco = "Rua das Palmeiras Imperiais, 820, casa 2",
            pagamento = Pagamento.PIX,
            comTroco = false,
            trocoCents = null,
            observacao = "",
            temLocalizacao = false,
            linhas = { c, dia ->
                listOfNotNull(
                    linha(
                        c, dia, "pizza", "pizzas",
                        Escolhas(
                            porEtapa = mapOf(
                                "et-p-tam" to listOf("op-p-familia"),
                                "et-p-sab" to listOf("op-p-calabresa", "op-p-portuguesa"),
                            ),
                        ),
                        quantidade = 1,
                    ),
                    linha(
                        c, dia, "pizza", "pizzas",
                        Escolhas(
                            porEtapa = mapOf(
                                "et-p-tam" to listOf("op-p-grande"),
                                "et-p-sab" to listOf("op-p-calabresa", "op-p-portuguesa"),
                                "et-p-bor" to listOf("op-p-catupiry"),
                            ),
                        ),
                        quantidade = 10,
                    ),
                    linha(
                        c, dia, "marmita", "marmitas",
                        Escolhas(
                            porEtapa = mapOf(
                                "et-m-tam" to listOf("op-m-g"),
                                "et-m-mis" to listOf("op-m-frango", "op-m-bife"),
                                "et-m-aco" to listOf("op-m-arroz", "op-m-feijao", "op-m-farofa"),
                            ),
                        ),
                        quantidade = 20,
                    ),
                )
            },
            OrderStatus.ACCEPTED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED,
        )

        // Pedido 2 (aceito): observação longa com alergia, ingrediente retirado, localização e dinheiro com troco p/ R$ 100.
        pedido(
            chave = "o2",
            cliente = "bruno",
            quando = agora - 600_000L,
            endereco = "Avenida dos Jacarandás, 1450, bloco B, apto 304",
            pagamento = Pagamento.DINHEIRO,
            comTroco = true,
            trocoCents = 10_000L,
            observacao = "Atenção na cozinha: alergia grave a amendoim, castanhas e camarão; separar os talheres, trocar a luva e não encostar em molho apimentado; tocar o interfone 304 bloco B e avisar na portaria se ninguém atender no primeiro toque.",
            temLocalizacao = true,
            linhas = { c, dia ->
                listOfNotNull(
                    linha(
                        c, dia, "hamburguer", "lanches",
                        Escolhas(
                            porEtapa = mapOf("et-h-adi" to listOf("op-h-bacon", "op-h-cheddar")),
                            semIngredientes = setOf("item/ing-h-ceb"),
                        ),
                        quantidade = 1,
                    ),
                    linha(
                        c, dia, "marmita", "marmitas",
                        Escolhas(
                            porEtapa = mapOf(
                                "et-m-tam" to listOf("op-m-m"),
                                "et-m-mis" to listOf("op-m-bife"),
                                "et-m-aco" to listOf("op-m-arroz", "op-m-feijao", "op-m-salada"),
                            ),
                            semIngredientes = setOf("op-m-bife/ing-ceb-bife"),
                        ),
                        quantidade = 1,
                    ),
                    linha(c, dia, "refri", "bebidas", Escolhas(), quantidade = 1),
                )
            },
            OrderStatus.ACCEPTED,
        )

        // Pedido 3 (novo): troco e Pix (pagamento dividido) + bebida alcoólica para conferir documento.
        pedido(
            chave = "o3",
            cliente = "carla",
            quando = agora - 300_000L,
            endereco = "Rua das Flores do Campo, 215, portão verde ao lado da padaria",
            pagamento = Pagamento.DINHEIRO,
            comTroco = true,
            trocoCents = 10_000L,
            observacao = "Metade no Pix e metade em dinheiro, preciso de troco para R$ 100,00; tocar a campainha do portão verde.",
            temLocalizacao = false,
            linhas = { c, dia ->
                listOfNotNull(
                    linha(
                        c, dia, "pizza", "pizzas",
                        Escolhas(
                            porEtapa = mapOf(
                                "et-p-tam" to listOf("op-p-grande"),
                                "et-p-sab" to listOf("op-p-calabresa", "op-p-queijos"),
                                "et-p-bor" to listOf("op-p-cheddar"),
                            ),
                        ),
                        quantidade = 1,
                    ),
                    linha(c, dia, "cerveja", "bebidas", Escolhas(), quantidade = 1),
                )
            },
        )
    }

    private fun conversaDe(cliente: String): String = "wa:" + cliente.take(1).repeat(64)

    private fun linha(
        c: CardapioDaCasa,
        dia: java.time.LocalDate,
        itemId: String,
        cardapioId: String,
        escolhas: Escolhas,
        quantidade: Int,
    ): LinhaDoCarrinho? {
        val aVenda = (situacao(c, itemId, dia) as? Situacao.AVenda)?.item ?: return null
        return montarLinha(aVenda, cardapioId, escolhas, quantidade)
    }

    private suspend fun pedido(
        chave: String,
        cliente: String,
        quando: Long,
        endereco: String,
        pagamento: Pagamento,
        comTroco: Boolean,
        trocoCents: Long?,
        observacao: String,
        temLocalizacao: Boolean,
        linhas: (CardapioDaCasa, java.time.LocalDate) -> List<LinhaDoCarrinho>,
        vararg passos: OrderStatus,
    ) {
        val lojaRepo = RoomLojaRepository(db)
        val loja = lojaRepo.loja(cliente, quando)
        val carrinho = linhas(loja.casa.cardapio, loja.casa.momento.dia)
        if (carrinho.isEmpty()) {
            println("VARRE|PEDIDO RECUSADO|$chave|carrinho vazio")
            return
        }
        val base = Pedido(
            montagem = Montagem(carrinho = carrinho, maiorDeIdade = true),
            parte = Parte.RESUMO,
            recebimento = Recebimento.ENTREGA,
            bairroId = "b1",
            endereco = endereco,
            enderecoConferido = true,
            temLocalizacao = temLocalizacao,
            pagamento = pagamento,
            comTroco = comTroco,
            trocoCents = trocoCents,
            observacao = observacao,
        )
        val pronto = (reexibir(base, null, loja) as? Andamento.Falar)?.pedido
        if (pronto == null || pronto.parte != Parte.RESUMO) {
            println("VARRE|PEDIDO RECUSADO|$chave|fora do resumo: ${pronto?.parte}")
            return
        }
        val store = OrderStore(db)
        val feito = store.gravarDoRestaurante(chave, cliente, conversaDe(cliente), pronto, quando) {
            lojaRepo.loja(cliente, quando)
        }
        if (feito !is ResultadoDaGravacao.Gravado) {
            println("VARRE|PEDIDO RECUSADO|$chave|$feito")
            return
        }
        for (passo in passos) store.moveStatus(feito.pedido.id, passo, agora - 240_000L, null)
    }

    private fun turnosDeMedicao(): List<Turno> =
        (1..7).map { Turno("tm-$it", "marmitas", it, aceitaDe = 600, entregaDe = 660, aceitaAte = 1080) } +
            (1..7).map { Turno("tp-$it", "pizzas", it, aceitaDe = 840, entregaDe = 870, aceitaAte = 1470) } +
            (1..7).map { Turno("tl-$it", "lanches", it, aceitaDe = 840, entregaDe = 870, aceitaAte = 1380) }

    private fun cardapioDeMedicao(): CardapioDaCasa = CardapioDaCasa(
        cardapios = listOf(
            Cardapio("marmitas", "Marmitas", TipoCardapio.PRINCIPAL, ordem = 0),
            Cardapio("pizzas", "Pizzas", TipoCardapio.PRINCIPAL, ordem = 1),
            Cardapio("lanches", "Lanches", TipoCardapio.PRINCIPAL, ordem = 2),
            Cardapio("bebidas", "Bebidas", TipoCardapio.ACOMPANHANTE, ordem = 3),
        ),
        categorias = listOf(
            Categoria("cat-marmitas", "marmitas", "Marmitas", ordem = 0),
            Categoria("cat-pizzas", "pizzas", "Pizzas", ordem = 0),
            Categoria("cat-lanches", "lanches", "Lanches artesanais", ordem = 0),
            Categoria("cat-bebidas", "bebidas", "Bebidas geladas", variosDeUmaVez = true, ordem = 0),
        ),
        itens = listOf(
            Item(
                id = "marmita",
                categoriaId = "cat-marmitas",
                nome = "Marmita executiva completa",
                descricao = "Arroz soltinho, feijão temperado na hora e mistura feita na chapa",
                ondeFicaOPreco = OndeFicaOPreco.TAMANHO,
                contem = setOf(Contem.GLUTEN, Contem.SOJA),
                ordem = 0,
            ),
            Item(
                id = "pizza",
                categoriaId = "cat-pizzas",
                nome = "Pizza artesanal da casa",
                descricao = "Massa de fermentação lenta assada em forno de pedra",
                ondeFicaOPreco = OndeFicaOPreco.SABORES,
                contem = setOf(Contem.GLUTEN, Contem.LEITE),
                ordem = 0,
            ),
            Item(
                id = "hamburguer",
                categoriaId = "cat-lanches",
                nome = "Hambúrguer artesanal duplo",
                descricao = "Dois discos de 150 g na brasa, queijo prato derretido e pão brioche",
                ondeFicaOPreco = OndeFicaOPreco.ITEM,
                precoCents = 3_290L,
                contem = setOf(Contem.GLUTEN, Contem.LEITE, Contem.OVO),
                retiraveis = listOf(
                    Ingrediente("ing-h-ceb", "Cebola roxa"),
                    Ingrediente("ing-h-tom", "Tomate"),
                    Ingrediente("ing-h-mol", "Molho especial"),
                ),
                ordem = 0,
            ),
            Item(
                id = "refri",
                categoriaId = "cat-bebidas",
                nome = "Refrigerante lata 350 ml",
                ondeFicaOPreco = OndeFicaOPreco.ITEM,
                precoCents = 600L,
                ordem = 0,
            ),
            Item(
                id = "cerveja",
                categoriaId = "cat-bebidas",
                nome = "Cerveja artesanal lata 350 ml",
                ondeFicaOPreco = OndeFicaOPreco.ITEM,
                precoCents = 1_190L,
                alcool = true,
                ordem = 1,
            ),
        ),
        etapas = listOf(
            Etapa("et-m-tam", "marmita", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa("et-m-mis", "marmita", TipoEtapa.ESCOLHA, "mistura", Limite(1, 1), mapOf("op-m-g" to Limite(1, 2)), ordem = 1),
            Etapa("et-m-aco", "marmita", TipoEtapa.ESCOLHA, "acompanhamentos", Limite(0, 3), ordem = 2),
            Etapa("et-p-tam", "pizza", TipoEtapa.TAMANHO, "tamanho", Limite(1, 1), ordem = 0),
            Etapa(
                "et-p-sab", "pizza", TipoEtapa.SABORES, "sabores", Limite(1, 2),
                mapOf(
                    "op-p-broto" to Limite(1, 1),
                    "op-p-grande" to Limite(1, 2),
                    "op-p-familia" to Limite(1, 2),
                ),
                ordem = 1,
            ),
            Etapa("et-p-bor", "pizza", TipoEtapa.ESCOLHA, "borda", Limite(0, 1), ordem = 2),
            Etapa("et-h-adi", "hamburguer", TipoEtapa.ESCOLHA, "adicionais", Limite(0, 5), ordem = 0),
        ),
        opcoes = listOf(
            OpcaoDaEtapa("op-m-p", "et-m-tam", "tam-p", precoCents = 1_890L, ordem = 0),
            OpcaoDaEtapa("op-m-m", "et-m-tam", "tam-m", precoCents = 2_490L, ordem = 1),
            OpcaoDaEtapa("op-m-g", "et-m-tam", "tam-g", precoCents = 2_800L, ordem = 2),
            OpcaoDaEtapa("op-m-frango", "et-m-mis", "oc-frango", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-m-bife", "et-m-mis", "oc-bife", precoCents = 0L, ordem = 1),
            OpcaoDaEtapa("op-m-picanha", "et-m-mis", "oc-picanha", precoCents = 1_200L, ordem = 2),
            OpcaoDaEtapa("op-m-arroz", "et-m-aco", "oc-arroz", precoCents = 0L, ordem = 0),
            OpcaoDaEtapa("op-m-feijao", "et-m-aco", "oc-feijao", precoCents = 0L, ordem = 1),
            OpcaoDaEtapa("op-m-farofa", "et-m-aco", "oc-farofa", precoCents = 0L, ordem = 2),
            OpcaoDaEtapa("op-m-salada", "et-m-aco", "oc-salada", precoCents = 0L, ordem = 3),
            OpcaoDaEtapa("op-p-broto", "et-p-tam", "oc-broto", ordem = 0),
            OpcaoDaEtapa("op-p-grande", "et-p-tam", "oc-grande", ordem = 1),
            OpcaoDaEtapa("op-p-familia", "et-p-tam", "oc-familia", ordem = 2),
            OpcaoDaEtapa(
                "op-p-calabresa", "et-p-sab", "oc-calabresa",
                precoPorTamanho = mapOf("op-p-broto" to 3_490L, "op-p-grande" to 5_800L, "op-p-familia" to 18_990L),
                grupo = "Tradicionais",
                ordem = 0,
            ),
            OpcaoDaEtapa(
                "op-p-portuguesa", "et-p-sab", "oc-portuguesa",
                precoPorTamanho = mapOf("op-p-broto" to 3_890L, "op-p-grande" to 6_200L, "op-p-familia" to 18_990L),
                grupo = "Tradicionais",
                ordem = 1,
            ),
            OpcaoDaEtapa(
                "op-p-queijos", "et-p-sab", "oc-queijos",
                precoPorTamanho = mapOf("op-p-broto" to 4_200L, "op-p-grande" to 6_800L, "op-p-familia" to 18_990L),
                grupo = "Especiais",
                ordem = 2,
            ),
            OpcaoDaEtapa("op-p-catupiry", "et-p-bor", "oc-catupiry", precoCents = 1_200L, ordem = 0),
            OpcaoDaEtapa("op-p-cheddar", "et-p-bor", "oc-cheddar", precoCents = 1_200L, ordem = 1),
            OpcaoDaEtapa("op-h-bacon", "et-h-adi", "oc-bacon", precoCents = 600L, ordem = 0),
            OpcaoDaEtapa("op-h-cheddar", "et-h-adi", "oc-cheddar-extra", precoCents = 650L, ordem = 1),
            OpcaoDaEtapa("op-h-carne", "et-h-adi", "oc-carne-extra", precoCents = 1_100L, ordem = 2),
        ),
        lista = listOf(
            OpcaoDaCasa("tam-p", "P"),
            OpcaoDaCasa("tam-m", "M"),
            OpcaoDaCasa("tam-g", "G"),
            OpcaoDaCasa("oc-frango", "Frango grelhado"),
            OpcaoDaCasa("oc-bife", "Bife acebolado", retiraveis = listOf(Ingrediente("ing-ceb-bife", "Cebola"))),
            OpcaoDaCasa("oc-picanha", "Picanha na chapa"),
            OpcaoDaCasa("oc-arroz", "Arroz branco"),
            OpcaoDaCasa("oc-feijao", "Feijão tropeiro"),
            OpcaoDaCasa("oc-farofa", "Farofa da casa"),
            OpcaoDaCasa("oc-salada", "Salada mista"),
            OpcaoDaCasa("oc-broto", "Broto"),
            OpcaoDaCasa("oc-grande", "Grande"),
            OpcaoDaCasa("oc-familia", "Família gigante"),
            OpcaoDaCasa("oc-calabresa", "Calabresa acebolada", retiraveis = listOf(Ingrediente("ing-ceb-cal", "Cebola"))),
            OpcaoDaCasa(
                "oc-portuguesa",
                "Portuguesa especial",
                retiraveis = listOf(Ingrediente("ing-ceb-por", "Cebola"), Ingrediente("ing-aze-por", "Azeitona")),
            ),
            OpcaoDaCasa("oc-queijos", "Quatro queijos gratinada"),
            OpcaoDaCasa("oc-catupiry", "Borda de catupiry"),
            OpcaoDaCasa("oc-cheddar", "Borda de cheddar cremoso"),
            OpcaoDaCasa("oc-bacon", "Bacon crocante"),
            OpcaoDaCasa("oc-cheddar-extra", "Queijo cheddar extra"),
            OpcaoDaCasa("oc-carne-extra", "Hambúrguer extra 150 g"),
        ),
    )

    // ---- Leitura ----

    @OptIn(InternalComposeUiApi::class)
    private fun janela(): SemanticsNode {
        val aberta = checkNotNull(controller).get()
        val views = listOf(aberta.window.decorView) + ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return views.filter { it.isAttachedToWindow }.mapNotNull { findRoot(it) }.last().semanticsOwner.unmergedRootSemanticsNode
    }

    private fun leTela() {
        val raiz = janela()
        for (no in raiz.walk()) {
            val texto = no.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text ?: continue
            val saida = mutableListOf<TextLayoutResult>()
            no.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(saida)
            val l = saida.firstOrNull() ?: continue
            val linhas = 0 until l.lineCount
            val maior = linhas.maxOfOrNull { l.getLineRight(it) - l.getLineLeft(it) } ?: 0f
            val motivos = mutableListOf<String>()
            if (linhas.any { l.isLineEllipsized(it) }) motivos += "RETICENCIAS"
            if (l.didOverflowHeight) motivos += "ALTURA"
            if (maior > l.size.width + 1f) motivos += "LARGURA"
            if (l.lineCount > 0 && l.getLineEnd(l.lineCount - 1) < texto.length) motivos += "FIM"
            for (i in 0 until l.lineCount - 1) {
                val f = l.getLineEnd(i)
                if (f in 1 until texto.length) {
                    val a = texto[f - 1]
                    val b = texto[f]
                    if ((a.isLetterOrDigit() && b.isLetterOrDigit()) || (a.isDigit() && b in ":,.") || (a in ":,." && b.isDigit())) motivos += "PARTIDA@$f"
                }
            }
            if (no.positionInRoot.x + no.size.width > raiz.size.width + 1f || no.positionInRoot.x < -1f) motivos += "FORA"
            val chave = "$onde|$texto"
            if (motivos.isNotEmpty() && vistos.add(chave)) {
                println("VARRE|$onde|${motivos.distinct().take(4).joinToString("+")}|linhas=${l.lineCount}|caixa=${l.size.width}x${l.size.height}|maior=${maior.toInt()}|${texto.replace('\n', ' ').take(90)}")
            }
        }
    }

    private fun varre(tela: String) {
        val base = onde
        onde = "$base $tela"
        var passos = 0
        repeat(2) { settle() }
        while (passos++ < 25) {
            leTela()
            val rolavel = janela().walk().filter {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            }.maxByOrNull { it.size.height } ?: break
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            if (eixo.maxValue() - eixo.value() <= 0.5f) break
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, rolavel.size.height * 0.6f)
            settle()
        }
        if (tela == "pedidos") println("VARRE|$onde|TEXTOS|${texts(checkNotNull(controller).get())}")
        println("VARRE|$onde|FIM DA TELA|passos=$passos|textos=${janela().walk().count { it.config.contains(SemanticsProperties.Text) }}")
        onde = base
    }

    private fun passo(nome: String, estado: AppNavigationState?, abre: (ShellTestActivity) -> Unit = {}) {
        try {
            val tela = relaunch(estado)
            repeat(12) { Thread.sleep(25); settle() }
            abre(tela)
            repeat(12) { Thread.sleep(25); settle() }
            varre(nome)
        } catch (falha: Throwable) {
            println("VARRE|$onde $nome|NAO ABRIU|${falha.message?.take(300)}")
        }
    }

    private fun ShellTestActivity.textosDoTopo(): List<String> =
        roots(this).last().walk().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text }.asSequence() }.toList()

    private fun ShellTestActivity.clicaNoTopo(rotulo: String): Boolean {
        val no = roots(this).last().walk().firstOrNull { candidato ->
            candidato.config.contains(SemanticsActions.OnClick) &&
                candidato.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: return false
        check(no.config[SemanticsActions.OnClick].action!!.invoke()) { "o botão '$rotulo' recusou o toque" }
        repeat(6) { Thread.sleep(20); settle() }
        return true
    }

    /** Rola verticalmente na janela do topo até o rótulo existir e toca nele. */
    private fun ShellTestActivity.vai(rotulo: String) {
        for (i in 0 until 30) {
            if (clicaNoTopo(rotulo)) return
            val rolavel = janela().walk().filter {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            }.maxByOrNull { it.size.height } ?: break
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            if (eixo.maxValue() - eixo.value() <= 0.5f) break
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, rolavel.size.height * 0.5f)
            settle()
        }
        error("sem '$rotulo'; tem ${textosDoTopo().take(40)}")
    }

    /** Rola a fileira horizontal de chips (ex.: cardápios em 320 dp / 2x) até o chip existir e toca nele. */
    private fun ShellTestActivity.vaiChip(rotulo: String) {
        for (i in 0 until 15) {
            if (clicaNoTopo(rotulo)) return
            val rolavel = janela().walk().filter {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.HorizontalScrollAxisRange)
            }.maxByOrNull { it.size.width } ?: break
            val eixo = rolavel.config[SemanticsProperties.HorizontalScrollAxisRange]
            if (eixo.maxValue() - eixo.value() <= 0.5f) break
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(rolavel.size.width * 0.5f, 0f)
            settle()
        }
        vai(rotulo)
    }

    /** Rola verticalmente na janela do topo até o controle com [descricao] de acessibilidade existir e toca nele. */
    private fun ShellTestActivity.vaiDescricao(descricao: String) {
        for (i in 0 until 30) {
            val no = roots(this).last().walk().firstOrNull { candidato ->
                candidato.config.contains(SemanticsActions.OnClick) &&
                    candidato.walk().any { filho ->
                        filho.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(descricao)
                    }
            }
            if (no != null) {
                check(no.config[SemanticsActions.OnClick].action!!.invoke()) { "o controle '$descricao' recusou o toque" }
                repeat(6) { Thread.sleep(20); settle() }
                return
            }
            val rolavel = janela().walk().filter {
                it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
            }.maxByOrNull { it.size.height } ?: break
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            if (eixo.maxValue() - eixo.value() <= 0.5f) break
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, rolavel.size.height * 0.5f)
            settle()
        }
        error("sem controle '$descricao'; tem ${textosDoTopo().take(40)}")
    }

    private fun ShellTestActivity.esperaTexto(trecho: String) {
        var tentativas = 0
        while (tentativas++ < 40) {
            if (textosDoTopo().any { it.contains(trecho) }) return
            Thread.sleep(25)
            settle()
        }
        error("não apareceu '$trecho'; tem ${textosDoTopo().take(40)}")
    }

    private fun ShellTestActivity.esperaCampoDeTexto() {
        var tentativas = 0
        while (tentativas++ < 40) {
            if (roots(this).last().walk().any { it.config.contains(SemanticsActions.SetText) }) return
            Thread.sleep(25)
            settle()
        }
        error("campo de texto não abriu; tem ${textosDoTopo().take(40)}")
    }

    private fun ShellTestActivity.enviaMensagem(mensagem: String) {
        val antes = textosDoTopo().size
        val campo = roots(this).last().walk().firstOrNull { it.config.contains(SemanticsActions.SetText) }
            ?: error("sem campo de mensagem; tem ${textosDoTopo().take(40)}")
        check(campo.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(mensagem))) { "campo recusou '$mensagem'" }
        settle()
        vai("Enviar")
        var tentativas = 0
        while (tentativas++ < 40) {
            if (textosDoTopo().size >= antes + 2) break
            Thread.sleep(25)
            settle()
        }
    }

    private fun rolaParaOTopo() {
        val rolavel = janela().walk().filter {
            it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        }.maxByOrNull { it.size.height } ?: return
        val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
        if (eixo.value() > 0.5f) {
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, -eixo.value())
            settle()
        }
    }

    private fun aba(aba: MainTab) = AppNavigationState(destination = Destination.Tab(aba))

    private fun mede(escala: Float) {
        val largura = org.robolectric.RuntimeEnvironment.getApplication().resources.configuration.screenWidthDp
        onde = "$largura@$escala"
        ShellTestActivity.fontScale = escala

        // Pedidos e detalhes dos três pedidos (novo, aceito e entregue).
        passo("pedidos", null)
        passo("pedido novo", null) { it.vai("Carla Mendes Rodrigues") }
        passo("pedido aceito", null) { it.vai("Bruno Oliveira Santos") }
        passo("pedido entregue", null) { it.vai("Ver todos"); it.vai("Ana Paula Ferreira") }

        // Cardápio, edição de um item de cada tipo, etapa e opção abertas.
        passo("cardapio", aba(MainTab.CARDAPIO))
        passo("item marmita", aba(MainTab.CARDAPIO)) { it.vai("Marmita executiva completa") }
        passo("etapa marmita", aba(MainTab.CARDAPIO)) { it.vai("Marmita executiva completa"); it.vai("Mistura") }
        passo("opcao marmita", aba(MainTab.CARDAPIO)) {
            it.vai("Marmita executiva completa")
            it.vai("Mistura")
            it.vaiDescricao("Mais opções de Bife acebolado")
        }
        passo("item pizza", aba(MainTab.CARDAPIO)) { it.vaiChip("Pizzas"); it.vai("Pizza artesanal da casa") }
        passo("etapa pizza", aba(MainTab.CARDAPIO)) { it.vaiChip("Pizzas"); it.vai("Pizza artesanal da casa"); it.vai("Sabores") }
        passo("opcao pizza", aba(MainTab.CARDAPIO)) {
            it.vaiChip("Pizzas")
            it.vai("Pizza artesanal da casa")
            it.vai("Sabores")
            it.vaiDescricao("Mais opções de Calabresa acebolada")
        }
        passo("item hamburguer", aba(MainTab.CARDAPIO)) { it.vaiChip("Lanches"); it.vai("Hambúrguer artesanal duplo") }
        passo("item bebida", aba(MainTab.CARDAPIO)) { it.vaiChip("Bebidas"); it.vai("Refrigerante lata 350 ml") }

        // Clientes e detalhe de um cliente.
        passo("clientes", aba(MainTab.CLIENTES))
        passo("cliente", aba(MainTab.CLIENTES)) { it.vai("Ana Paula Ferreira") }

        // Casa e cada linha tocável que abre tela, folha ou diálogo, inclusive horários e relógio de turno.
        passo("casa", aba(MainTab.ADEGA))
        passo("Horários de atendimento", aba(MainTab.ADEGA)) {
            it.vai("Horários de atendimento")
            it.esperaTexto("Salvar horários")
        }
        passo("turno relogio", aba(MainTab.ADEGA)) {
            it.vai("Horários de atendimento")
            it.esperaTexto("Salvar horários")
            it.vaiDescricao("Pedidos desde, 10:00")
        }
        passo("turno dias", aba(MainTab.ADEGA)) {
            it.vai("Horários de atendimento")
            it.esperaTexto("Salvar horários")
            it.vai(textoDosDias((1..7).toSet()))
        }
        for (linha in listOf(
            "Bairros e taxas",
            "Pedido mínimo",
            "Tempo de entrega",
            "Tempo de retirada",
            "Endereço da casa",
            "Pix com a chave da casa",
            "Parar álcool a partir de",
            "Nome da casa",
            "Como o cliente escolhe",
            "WhatsApp da cozinha",
        )) {
            passo(linha, aba(MainTab.ADEGA)) { it.vai(linha) }
        }
        passo("editar bairro", aba(MainTab.ADEGA)) {
            it.vai("Bairros e taxas")
            it.vai("Jardim das Laranjeiras Norte")
        }
        passo("Testar o robô", aba(MainTab.ADEGA)) {
            it.vai("Testar o robô")
            it.esperaCampoDeTexto()
        }

        // Instalação e cada item dela, bateria e guia do robô.
        passo("instalacao", AppNavigationState(destination = Destination.Instalacao))
        for (item in InstallItem.entries) passo(item.label, AppNavigationState(destination = Destination.InstalacaoItem(item)))
        passo("bateria", AppNavigationState(destination = Destination.Bateria))
        passo("robo guia", AppNavigationState(destination = Destination.RoboGuia))

        // "Testar conversa" com duas mensagens enviadas.
        passo("testar conversa", aba(MainTab.CARDAPIO)) {
            it.vai("Marmita executiva completa")
            it.vai("Testar conversa")
            it.esperaCampoDeTexto()
            it.enviaMensagem("Oi")
            it.enviaMensagem("Ana")
            rolaParaOTopo()
        }
    }

    @Test fun `mede 320 em 1x`() = mede(1f)

    @Test fun `mede 320 em 1_3x`() = mede(1.3f)

    @Test fun `mede 320 em 2x`() = mede(2f)

    @Test @Config(sdk = [34], qualifiers = W360) fun `mede 360 em 1x`() = mede(1f)

    @Test @Config(sdk = [34], qualifiers = W360) fun `mede 360 em 1_3x`() = mede(1.3f)

    @Test @Config(sdk = [34], qualifiers = W360) fun `mede 360 em 2x`() = mede(2f)
}
