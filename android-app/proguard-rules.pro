# Regras R8 preparadas para release hardening. `isMinifyEnabled = false` continua desligado em
# android-app/build.gradle.kts até validar um APK release minificado em aparelho/testes e guardar mapping.txt.
#
# Checklist antes de ligar `isMinifyEnabled = true`:
# 1. Validar APK release minificado com as regras abaixo e guardar mapping.txt de cada release.
# 2. Conferir criação reflexiva de ViewModel e persistência/restauração de todos os enums abaixo.
# 3. Conferir legibilidade de stack traces e `error.javaClass.simpleName` nos logs de diagnóstico.

# Stack traces legíveis em diagnóstico/relatórios.
-keepattributes SourceFile,LineNumberTable

# Nomes de exceções usados em logs (`error.javaClass.simpleName`); `-keepnames` ainda permite podar classes mortas.
-keepnames class * extends java.lang.Throwable

# R8 não encontra RuntimeEnvironment no APK de produção (`Class.forName` em AndroidKeyStoreSecretBox para Robolectric).
-dontwarn org.robolectric.RuntimeEnvironment

# ViewModel criado por reflexão (`ContatosFluxo`).
-keep class com.barberflow.app.contatos.ContatosFluxo {
    <init>();
    <init>(androidx.lifecycle.SavedStateHandle);
}

# Enums persistidos/restaurados por nome (`valueOf` / `entries.firstOrNull { it.name == ... }`) no Rango em Dia.
-keep enum com.barberflow.app.adega.conversation.OrderStep { *; }
-keep enum com.barberflow.app.adega.domain.OrderStatus { *; }
-keep enum com.barberflow.app.adega.domain.AttentionReason { *; }
-keep enum com.barberflow.app.adega.domain.PaymentMethod { *; }
-keep enum com.barberflow.app.adega.domain.Temperature { *; }
-keep enum com.barberflow.app.cardapio.Recebimento { *; }
-keep enum com.barberflow.app.cardapio.Pagamento { *; }
-keep enum com.barberflow.app.cardapio.Parte { *; }
-keep enum com.barberflow.app.cardapio.Tela { *; }
-keep enum com.barberflow.app.cardapio.TipoCardapio { *; }
-keep enum com.barberflow.app.cardapio.TipoEtapa { *; }
-keep enum com.barberflow.app.cardapio.OndeFicaOPreco { *; }
-keep enum com.barberflow.app.cardapio.Contem { *; }
-keep enum com.barberflow.app.cardapio.Jeito { *; }
-keep enum com.barberflow.app.cardapio.TipoDeProduto { *; }
-keep enum com.barberflow.app.cardapio.ComoVeio { *; }
-keep enum com.barberflow.app.contatos.FiltroContatos { *; }
-keep enum com.barberflow.app.contatos.EtapaContatos { *; }
-keep enum com.barberflow.app.contatos.ContatosCaminho { *; }
-keep enum com.barberflow.app.instalacao.TelaAjustePasso2 { *; }
-keep enum com.barberflow.app.ui.shell.MainTab { *; }
-keep enum com.barberflow.app.ui.shell.InstallItem { *; }
-keep enum com.barberflow.app.ui.FeedbackKind { *; }

# Enums persistidos/usados como chave por nome (`.name` em RobotAlerts/RobotWatchState e ActivationPanel).
-keep enum com.barberflow.app.messaging.RobotAlertKind { *; }
-keep enum com.barberflow.app.activation.ActivationPlan { *; }

# Enums persistidos/hasheados por nome ou serializados no Bundle (`rememberSaveable`).
-keep enum com.barberflow.app.messaging.OperationalIdentitySource { *; }
-keep enum com.barberflow.app.clientesconversas.FiltroClientes { *; }
-keep enum com.barberflow.app.contatos.TipoEscolha { *; }
-keep enum com.barberflow.app.adega.ui.AdegaSheet { *; }
-keep enum com.barberflow.app.restaurante.ui.TelaDoFluxo { *; }
-keep enum com.barberflow.app.restaurante.ui.AlvoAcabou { *; }
-keep enum com.barberflow.app.restaurante.ui.CampoHora { *; }
