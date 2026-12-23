package com.barberflow.app.cardapio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RascunhoDeHorariosTest {
    private fun geradorDeIds(prefixo: String = "n"): () -> String {
        var i = 0
        return { "$prefixo${++i}" }
    }

    @Test fun minutoDoDiaERelogioNaViradaDasSeisEMadrugada() {
        assertEquals(1440, minutoDoDia(0))
        assertEquals(1440, minutoDoDia(0, fim = true))
        assertEquals(1470, minutoDoDia(30))
        assertEquals(1470, minutoDoDia(30, fim = true))
        assertEquals(1799, minutoDoDia(359))
        assertEquals(1799, minutoDoDia(359, fim = true))

        assertEquals(360, minutoDoDia(360, fim = false))
        assertEquals(1800, minutoDoDia(360, fim = true))

        assertEquals(361, minutoDoDia(361))
        assertEquals(600, minutoDoDia(600))
        assertEquals(1080, minutoDoDia(1080))
        assertEquals(1439, minutoDoDia(1439))

        assertEquals(0, relogio(1440))
        assertEquals(30, relogio(1470))
        assertEquals(359, relogio(1799))
        assertEquals(360, relogio(360))
        assertEquals(360, relogio(1800))
        assertEquals(1439, relogio(1439))

        // Ida e volta para todos os minutos do relógio e do dia da casa.
        for (r in 0 until 24 * 60) {
            assertEquals(r, relogio(minutoDoDia(r, fim = false)))
            assertEquals(r, relogio(minutoDoDia(r, fim = true)))
        }
        for (m in VIRADA_MINUTO until FIM_DO_DIA_MINUTO) {
            assertEquals(m, minutoDoDia(relogio(m), fim = false))
        }
        for (m in (VIRADA_MINUTO + 1)..FIM_DO_DIA_MINUTO) {
            assertEquals(m, minutoDoDia(relogio(m), fim = true))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun minutoDoDiaRecusaNegativo() {
        minutoDoDia(-1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun minutoDoDiaRecusaAposMeiaNoite() {
        minutoDoDia(1440)
    }

    @Test fun gruposDeUsaDiasIguaisEIgnoraOutrosCardapios() {
        val turnos = listOf(
            Turno("m1", "marmita", 1, 600, 660, 840),
            Turno("m2", "marmita", 2, 600, 660, 840),
            Turno("m6", "marmita", 6, 600, 660, 840),
            Turno("p2", "pizza", 2, 1080, 1110, 1380),
            Turno("p3", "pizza", 3, 1080, 1110, 1380),
            Turno("p4", "pizza", 4, 1080, 1110, 1380),
            Turno("p5", "pizza", 5, 1080, 1110, 1470),
            Turno("p6", "pizza", 6, 1080, 1110, 1470),
            Turno("p7", "pizza", 7, 1080, 1110, 1380),
        )

        assertEquals(
            listOf(GrupoDeDias(setOf(1, 2, 6), listOf(HorarioDaTela(600, 660, 840)))),
            gruposDe(turnos, "marmita"),
        )
        assertEquals(
            listOf(
                GrupoDeDias(setOf(2, 3, 4, 7), listOf(HorarioDaTela(1080, 1110, 1380))),
                GrupoDeDias(setOf(5, 6), listOf(HorarioDaTela(1080, 1110, 1470))),
            ),
            gruposDe(turnos, "pizza"),
        )
        assertEquals(emptyList<GrupoDeDias>(), gruposDe(turnos, "bebidas"))
    }

    @Test fun turnosDeMantemIdsIguaisEIntocaOutrosCardapiosNaMesmaOrdem() {
        val b1 = Turno("b1", "burguer", 1, 1080, 1110, 1380)
        val m1 = Turno("m1", "marmita", 1, 600, 660, 840)
        val p5 = Turno("p5", "pizza", 5, 1080, 1110, 1470)
        val m2 = Turno("m2", "marmita", 2, 600, 660, 840)
        val p6 = Turno("p6", "pizza", 6, 1080, 1110, 1470)
        val atuais = listOf(b1, m1, p5, m2, p6)

        // Sem mudar nada em marmita, nenhum id novo é gerado e os outros ficam intocados na mesma ordem.
        var gerou = false
        val semMudanca = turnosDe("marmita", gruposDe(atuais, "marmita"), atuais) { gerou = true; "novo" }
        assertFalse(gerou)
        assertEquals(listOf(b1, p5, p6), semMudanca.filter { it.cardapioId != "marmita" })
        assertEquals(listOf(m1, m2), semMudanca.filter { it.cardapioId == "marmita" })

        // Mantém segunda igual, muda terça e acrescenta quarta: só terça e quarta ganham id novo.
        val gruposEditados = listOf(
            GrupoDeDias(setOf(1), listOf(HorarioDaTela(600, 660, 840))),
            GrupoDeDias(setOf(2, 3), listOf(HorarioDaTela(600, 660, 900))),
        )
        val atualizados = turnosDe("marmita", gruposEditados, atuais, geradorDeIds("t"))
        assertEquals(listOf(b1, p5, p6), atualizados.filter { it.cardapioId != "marmita" })
        assertEquals(
            listOf(
                Turno("m1", "marmita", 1, 600, 660, 840),
                Turno("t1", "marmita", 2, 600, 660, 900),
                Turno("t2", "marmita", 3, 600, 660, 900),
            ),
            atualizados.filter { it.cardapioId == "marmita" },
        )
        assertEquals(emptyList<String>(), conferirTurnos(atualizados))
        assertEquals(gruposEditados, gruposDe(atualizados, "marmita"))
    }

    @Test fun comDiasTrocaDiasTiraDosOutrosERemoveGrupoQueFicarSemDia() {
        val g0 = GrupoDeDias(setOf(2, 3, 4, 7), listOf(HorarioDaTela(1080, 1110, 1380)))
        val g1 = GrupoDeDias(setOf(5, 6), listOf(HorarioDaTela(1080, 1110, 1470)))
        val base = listOf(g0, g1)

        // Passa sexta para o primeiro grupo: o segundo fica só com sábado.
        val moveuSexta = comDias(base, 0, setOf(2, 3, 4, 5, 7))
        assertEquals(
            listOf(
                g0.copy(dias = setOf(2, 3, 4, 5, 7)),
                g1.copy(dias = setOf(6)),
            ),
            moveuSexta,
        )

        // Passa sexta e sábado para o primeiro grupo: o segundo fica sem dia e some.
        val absorveu = comDias(base, 0, setOf(2, 3, 4, 5, 6, 7))
        assertEquals(listOf(g0.copy(dias = setOf(2, 3, 4, 5, 6, 7))), absorveu)

        // Deixar o próprio grupo sem dia remove o grupo.
        val apagouPrimeiro = comDias(base, 0, emptySet())
        assertEquals(listOf(g1), apagouPrimeiro)

        // Índice fora da faixa devolve a lista intacta.
        assertEquals(base, comDias(base, 5, setOf(1)))
        assertEquals(base, comDias(base, -1, setOf(1)))
    }

    @Test fun erroDoGrupoConfereCadaCaso() {
        val manha = HorarioDaTela(600, 660, 840)
        val noite = HorarioDaTela(1080, 1110, 1470)

        assertNull(erroDoGrupo(GrupoDeDias(setOf(1, 2, 3), listOf(manha))))
        assertNull(erroDoGrupo(GrupoDeDias(setOf(5, 6), listOf(manha, noite))))
        // Turnos colados (14:00 e 14:00), entrega igual ao início e entrega após o fim são aceitos por conferirTurnos.
        assertNull(erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(360, 360, 840), HorarioDaTela(840, 1000, 1800)))))
        assertNull(erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(540, 720, 660)))))
        // Dois horários fora de ordem que não se cruzam são válidos.
        assertNull(erroDoGrupo(GrupoDeDias(setOf(1), listOf(noite, manha))))

        assertEquals(ErroDeHorario.SEM_DIA, erroDoGrupo(GrupoDeDias(emptySet(), listOf(manha))))
        assertEquals(ErroDeHorario.SEM_DIA, erroDoGrupo(GrupoDeDias(setOf(8), listOf(manha))))
        assertEquals(ErroDeHorario.FIM_ANTES_DO_COMECO, erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(840, 840, 840)))))
        assertEquals(ErroDeHorario.FIM_ANTES_DO_COMECO, erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(900, 900, 840)))))
        assertEquals(ErroDeHorario.FIM_ANTES_DO_COMECO, erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(300, 600, 840)))))
        assertEquals(ErroDeHorario.FIM_ANTES_DO_COMECO, erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(1080, 1110, 1830)))))
        assertEquals(ErroDeHorario.ENTREGA_ANTES_DO_PEDIDO, erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(660, 600, 840)))))
        assertEquals(ErroDeHorario.ENTREGA_ANTES_DO_PEDIDO, erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(660, 1830, 840)))))
        assertEquals(
            ErroDeHorario.HORARIOS_SE_CRUZAM,
            erroDoGrupo(GrupoDeDias(setOf(1), listOf(HorarioDaTela(600, 660, 900), HorarioDaTela(840, 900, 1080)))),
        )
        assertEquals(
            ErroDeHorario.HORARIOS_SE_CRUZAM,
            erroDoGrupo(
                GrupoDeDias(
                    setOf(1),
                    listOf(
                        HorarioDaTela(360, 360, 600),
                        HorarioDaTela(600, 600, 840),
                        HorarioDaTela(840, 840, 1080),
                    ),
                ),
            ),
        )
    }

    @Test fun varreduraDeGruposVariadosConcordaComConferirTurnos() {
        val diasCandidatos = listOf(emptySet(), setOf(0), setOf(1), setOf(5, 6), (1..7).toSet(), setOf(1, 8))
        val minutos = listOf(300, 360, 600, 840, 1080, 1440, 1470, 1800, 1830)
        val horarios = buildList {
            for (de in minutos) {
                for (ate in minutos) {
                    for (entrega in listOf(de - 60, de, de + 60, ate, 1830)) {
                        add(HorarioDaTela(de, entrega, ate))
                    }
                }
            }
        }
        val amostra = horarios.filterIndexed { i, _ -> i % 7 == 0 }

        var testados = 0
        fun checar(g: GrupoDeDias) {
            testados++
            val erro = erroDoGrupo(g)
            val gerados = turnosDe("c", listOf(g), emptyList(), geradorDeIds("v"))
            val recusados = conferirTurnos(gerados)
            if (erro == null) {
                assertEquals("grupo sem erro não pode gerar turno recusado: $g", emptyList<String>(), recusados)
            }
            if (g.dias.isNotEmpty() && g.horarios.isNotEmpty()) {
                assertEquals("concordância exata para $g", erro == null, recusados.isEmpty())
            }
        }

        // Um horário por grupo: varre todos os horários gerados com vários conjuntos de dias.
        for (dias in diasCandidatos) {
            for (h in horarios) {
                checar(GrupoDeDias(dias, listOf(h)))
            }
        }
        // Dois horários no mesmo dia (cruzados, colados, invertidos, inválidos).
        for (a in amostra) {
            for (b in amostra) {
                checar(GrupoDeDias(setOf(5, 6), listOf(a, b)))
            }
        }
        // Três horários válidos individualmente sempre falham nos dois.
        checar(
            GrupoDeDias(
                setOf(1),
                listOf(
                    HorarioDaTela(360, 360, 500),
                    HorarioDaTela(600, 600, 700),
                    HorarioDaTela(800, 800, 900),
                ),
            ),
        )
        assertTrue("esperava varrer milhares de casos, foram $testados", testados > 5_000)
    }
}
