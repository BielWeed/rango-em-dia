import sys
espera,atraso=sys.argv[1:]
p="android-app/src/test/java/com/barberflow/app/ui/RotationSaveDefectsTest.kt"
s=open(p,encoding="utf-8",newline="").read().replace("\r\n","\n")
if espera=="nova":
    a="                settle()\n                settled++\n            }\n"; assert s.count(a)==1
    s=s.replace(a,"                settle()\n                settled++\n            } else {\n                // Banco lento no CI: com o relogio parado a tela recebe o resultado e nunca desenha. Um quadro por volta basta.\n                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))\n            }\n")
    if "import java.time.Duration\n" not in s: s=s.replace("import java.util.TimeZone\n","import java.time.Duration\nimport java.util.TimeZone\n",1); assert "import java.time.Duration\n" in s
if atraso!="0":
    i=s.index("fun `rotating while erasing all data still"); j=s.index("soltar.countDown()",i)
    s=s[:j]+"Thread { Thread.sleep(%sL); soltar.countDown() }.start()"%atraso+s[j+len("soltar.countDown()"):]
open(p,"w",encoding="utf-8",newline="").write(s)
