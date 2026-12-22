# Contrato de licença

Resta neste diretório apenas o esquema JSON do token de ativação assinado
(`license-claims.schema.json`). O produto opera no modelo de venda única sem
servidor: não há mais contratos de webhook, checkout ou cadastro remoto.

## Formato do token (`license-claims.schema.json`)

O código de ativação é um JWS compacto assinado com **ES256** (EC P-256,
assinatura JOSE `r || s` de 64 bytes) no formato `header.claims.signature`
(Base64url sem padding):

- **Cabeçalho:** `{"alg":"ES256","typ":"JWT","kid":"<id-da-chave>"}`.
- **Claims obrigatórios (sem campos extras):** `version` (`1`), `licenseId`,
  `businessId`, `deviceId`, `plan`, `status`, `issuedAt` e `expiresAt`.
- **Ativação offline (venda única):** a ferramenta do dono (`:license-tool`)
  emite tokens com `plan="lifetime"`, `status="active"`, `expiresAt=null` e
  `businessId == deviceId` (UUID v8 derivado de `ANDROID_ID` + `packageName`).

O esquema preserva os valores de `plan` e `status` do contrato original para
manter o `LicenseVerifier` inalterado. No modo de venda única, o aplicativo
embute somente chaves públicas SPKI (`android-app/licensing-keys.json`),
verifica assinatura, `businessId`/`deviceId` e aceita exclusivamente
`plan="lifetime"` com `status="active"` e `expiresAt=null`. Qualquer falha de
leitura ou verificação mantém a automação travada (*fail-closed*).

## Verificação local

Na raiz do repositório, execute:

```bash
python3 -B -m unittest discover -s contracts/tests -v
```

Os testes validam as restrições do esquema `license-claims.schema.json`
(campos fechados, versão `1` e regra de `plan="lifetime"` com `expiresAt=null`
e `status="active"`).
