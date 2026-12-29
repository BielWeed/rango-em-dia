package com.barberflow.app.restaurante.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.Categoria
import com.barberflow.app.cardapio.categoriasPara
import com.barberflow.app.cardapio.comCategoria
import com.barberflow.app.cardapio.comNomeDaCategoria
import com.barberflow.app.cardapio.comNovaCategoria
import com.barberflow.app.cardapio.comVariosDeUmaVez
import com.barberflow.app.cardapio.podeVariosDeUmaVez
import com.barberflow.app.messaging.safeTake

private const val MAX_NOME_CATEGORIA = 40

/** Em que parte do cardápio o item aparece: escolher, criar outra ou trocar o nome da que está. Só mexe no rascunho. */
@Composable
internal fun DialogoCategoria(
    rascunho: CardapioDaCasa,
    itemId: String,
    atual: Categoria,
    novoId: () -> String,
    habilitado: Boolean,
    onFechar: () -> Unit,
    onMudar: (CardapioDaCasa) -> Unit,
) {
    // "" = a lista; "nova" = criar; "nome" = trocar o nome da atual.
    var modo by rememberSaveable { mutableStateOf("") }
    var escrito by rememberSaveable { mutableStateOf("") }
    val pronto = escrito.trim()
    val cores = MaterialTheme.colorScheme
    DialogoBase(onDismissRequest = onFechar) {
        Text(
            text = when (modo) { "nova" -> "Nova categoria"; "nome" -> "Nome da categoria"; else -> "Categoria do item" },
            style = MaterialTheme.typography.titleLarge,
            color = cores.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (modo.isEmpty()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                for (categoria in categoriasPara(rascunho, itemId)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(selected = categoria.id == atual.id, enabled = habilitado, role = Role.RadioButton) {
                                onMudar(rascunho.comCategoria(itemId, categoria.id))
                            },
                    ) {
                        RadioButton(selected = categoria.id == atual.id, onClick = null, modifier = Modifier.padding(end = 12.dp))
                        Text(text = categoria.nome, style = MaterialTheme.typography.bodyLarge, color = cores.onSurface)
                    }
                }
            }
            TextButton(onClick = { escrito = ""; modo = "nova" }, enabled = habilitado, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("+ Nova categoria") }
            if (atual.variosDeUmaVez || rascunho.podeVariosDeUmaVez(atual.id)) {
                TextButton(
                    onClick = { onMudar(rascunho.comVariosDeUmaVez(atual.id, !atual.variosDeUmaVez)) },
                    enabled = habilitado,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(if (atual.variosDeUmaVez) "${atual.nome}: escolher um por vez" else "${atual.nome}: escolher vários de uma vez")
                }
            }
            TextButton(onClick = { escrito = atual.nome; modo = "nome" }, enabled = habilitado, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Mudar o nome de ${atual.nome}")
            }
        } else {
            OutlinedTextField(
                value = escrito,
                onValueChange = { escrito = safeTake(it.replace('\n', ' ').replace('\r', ' '), MAX_NOME_CATEGORIA) },
                label = { Text("Nome") },
                singleLine = true,
                supportingText = { Text("O cliente vê este nome na conversa.") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { onMudar(if (modo == "nova") rascunho.comNovaCategoria(itemId, pronto, novoId) else rascunho.comNomeDaCategoria(atual.id, pronto)) },
                enabled = habilitado && pronto.isNotEmpty(),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Pronto") }
        }
        TextButton(onClick = onFechar, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Cancelar") }
    }
}
