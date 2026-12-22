package com.barberflow.app.screens

/**
 * Como as telas rodam uma ação que grava: devolve o texto de resultado que o app mostra no topo.
 * É o `execute` do OperationalApp (fica ocupado, captura erro, nunca deixa a tela quebrar).
 */
internal typealias Execute = (suspend () -> String) -> Unit
