import sys
atraso,giro=sys.argv[1:]
p="android-app/src/test/java/com/barberflow/app/ui/RotationSaveDefectsTest.kt"
s=open(p,encoding="utf-8",newline="").read().replace("\r\n","\n")
i=s.index("fun `rotating while erasing all data still"); j=s.index("soltar.countDown()",i)
s=s[:j]+"Thread { Thread.sleep(%sL); System.out.println(\"@@D soltou \" + System.nanoTime()/1000000); soltar.countDown() }.start()"%atraso+s[j+len("soltar.countDown()"):]
if giro=="sem":
    k=s.index("rotated = recreateActivity()",i); s=s[:k]+"rotated = activity"+s[k+len("rotated = recreateActivity()"):]
k=s.index("            assertTrue(\n                \"o resultado da exclus",i)
s=s[:k]+'''            fun foto(q: String) {
                val e = androidx.lifecycle.ViewModelProvider(rotated)[com.barberflow.app.OperationalExecutionViewModel::class.java].state
                System.out.println("@@D $q ms=${System.nanoTime() / 1000000} busy=${e.busy} voo=${e.inFlight.get()} aviso=${e.pendingFeedback} commit=${e.commitSeq} falha=${e.failureSeq} manut=${com.barberflow.app.data.DataMaintenanceLock.isMaintenanceActive} aparece=${texts(rotated).any { it == ERASE_COMPLETE_MESSAGE }} outros=${texts(rotated).filter { "pag" in it && it.length < 160 }}")
            }
            for (n in 1..16) { awaitCondition(600L) { false.also { if (System.nanoTime() % 5L == 0L) Unit } || texts(rotated).any { it == ERASE_COMPLETE_MESSAGE } || n < 0 }.also { foto("volta $n") }; if (texts(rotated).any { it == ERASE_COMPLETE_MESSAGE }) break }
            Thread.getAllStackTraces().filter { (t, st) -> st.any { "barberflow" in it.className || "room" in it.className } }.forEach { (t, st) -> System.out.println("@@T ${t.name} ${t.state}\\n" + st.take(28).joinToString("\\n") { "@@T    $it" }) }
'''+s[k:]
# cada volta dura no maximo 1 s de verdade
s=s.replace("val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)\n        var settled","val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(if (maxVirtualMs == 600L) 600 else 10_000)\n        var settled",1)
s=s.replace("queryHook?.invoke(sqlQuery)","if (\"VACUUM\" in sqlQuery || \"wal_checkpoint\" in sqlQuery || \"copia_limpeza\" in sqlQuery) System.out.println(\"@@D sql \" + sqlQuery.take(60) + \" \" + System.nanoTime() / 1000000)\n                            queryHook?.invoke(sqlQuery)",1)
open(p,"w",encoding="utf-8",newline="").write(s)
