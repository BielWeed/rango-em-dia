package com.barberflow.app.lojapronta

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.barberflow.app.LocalOperationalExecutionState
import com.barberflow.app.MainActivity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BancoDanificado
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.ui.theme.BarberTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * A porta do arquivo com a loja pronta: o toque no arquivo dentro do WhatsApp chega aqui, e a primeira abertura do app também. É a única
 * tela que aceita algo de outro aplicativo, e nada é gravado sem o "Sim, é o meu".
 */
@AndroidEntryPoint
class LojaProntaActivity : ComponentActivity() {
    @Inject lateinit var database: AppDatabase
    private val fluxo: LojaProntaFluxo by viewModels {
        viewModelFactory { initializer { LojaProntaFluxo(applicationContext, database) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        fluxo.iniciar(intent, recriada = savedInstanceState != null)
        addOnNewIntentListener { novo ->
            setIntent(novo)
            fluxo.receber(novo)
        }
        setContent {
            BarberTheme {
                val tela = fluxo.tela
                LaunchedEffect(tela) { if (tela is TelaDaLoja.Sair) sair(tela.para) }
                CompositionLocalProvider(LocalOperationalExecutionState provides fluxo.execucao) {
                    LojaProntaTelas(fluxo, abrirWhatsApp = intentDoWhatsApp()?.let { { abrirWhatsApp(it) } }, sair = ::sair)
                }
            }
        }
    }

    private fun intentDoWhatsApp(): Intent? =
        listOf("com.whatsapp.w4b", "com.whatsapp").firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }

    private fun abrirWhatsApp(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            fluxo.aviso = "Não foi possível abrir o WhatsApp."
        }
    }

    private fun sair(para: Saida) {
        val app = when (para) {
            Saida.CARDAPIO -> MainActivity.openTabIntent(this, MainTab.CARDAPIO)
            Saida.ATIVACAO -> MainActivity.openActivationIntent(this)
            Saida.ROBO -> MainActivity.openRoboGuiaIntent(this)
            Saida.APP -> Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(app)
        finish()
    }

    companion object {
        /** A conferência que ficou pela metade; sem nada pendente, a tela só volta para o app. */
        fun conferirIntent(context: Context): Intent =
            Intent(context, LojaProntaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /**
         * O que mostrar por cima do app quando ele é aberto pelo ícone: a conferência que ficou pela metade ou, em celular vazio, a
         * pergunta do arquivo. `null` = nada, e em qualquer falha também: esta porta nunca impede o app de abrir.
         */
        internal suspend fun aoAbrirOApp(context: Context, db: AppDatabase): Intent? = withContext(Dispatchers.IO) {
            try {
                esquecerConferenciaSemLoja(context, db)
                val conferencia = ConferenciaDaLoja(context)
                val vazia = casaVazia(context, db)
                val mostrar = BancoDanificado.observar(context).value == null &&
                    (conferencia.pendente() || (vazia && !conferencia.vaiCadastrar))
                if (mostrar) conferirIntent(context) else null
            } catch (cancelado: CancellationException) {
                throw cancelado
            } catch (_: Exception) {
                null
            }
        }
    }
}
