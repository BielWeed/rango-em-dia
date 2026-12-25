package com.barberflow.app.adega.domain

/** O que toca o celular da casa mesmo com a conversa já esperando por ela. Na ordem em que se anuncia quando a mensagem traz dois. */
enum class AssuntoGrave(/** O que vai para a memória do celular no lugar do nome: é dado de saúde ligado a uma conversa. Nunca reaproveite um número. */ val numero: Int) {
    ALERGIA(1), PASSOU_MAL(2), CANCELAR(3), QUEIXA(4), DINHEIRO(5),
    /** Quem já recebeu a comida contou algo que nenhuma regra conhece: pode ser queixa ou elogio. Divide o toque com a queixa, e por isso o número dela. */
    RECADO(4),
}
