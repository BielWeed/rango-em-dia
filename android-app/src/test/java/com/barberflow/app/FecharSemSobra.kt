package com.barberflow.app

import android.os.Looper
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * Fecha a tela e entrega o que ficou na fila principal. O Robolectric apaga essa fila entre um teste e outro, mas o despachante do Compose
 * dura o processo inteiro: com um recado dele apagado, ele se acha ocupado, e a tela do teste seguinte desenha uma vez e nunca mais anda.
 */
internal fun ActivityController<*>.fecharSemSobra() {
    shadowOf(Looper.getMainLooper()).idle()
    if (!get().isDestroyed) destroy()
    shadowOf(Looper.getMainLooper()).idle()
}
