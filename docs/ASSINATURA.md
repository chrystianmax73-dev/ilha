# Assinatura do app

O Android só atualiza um app instalado se o APK novo vier assinado com a **mesma chave**. A chave da Ilha foi criada em 02/12/2026 e vale até 2126.

## Impressão digital do certificado

Isto é público e **não é segredo**. Serve para conferir que um APK é o oficial.

| | |
|---|---|
| Titular | `CN=Ilha` |
| Alias | `ilha` |
| SHA-256 | `74:41:4A:8D:0F:B7:DD:D1:79:7E:0C:1B:AA:6C:B9:2F:C7:E2:B7:5D:AE:04:C7:E0:46:88:6C:8F:F7:1C:86:53` |
| SHA-1 | `52:06:8B:01:5E:3A:94:01:66:05:2B:60:CD:B9:D8:75:E7:0E:D2:58` |

Para conferir um APK: `apksigner verify --print-certs ilha.apk` e compare o "SHA-256 digest" (sem os dois-pontos, em minúsculas).

## O que é segredo

O arquivo `ilha-release.jks` e as senhas. **Nunca** entram no repositório (`*.jks` está no `.gitignore`).

## Configurar o GitHub (uma vez)

Em Settings → Secrets and variables → Actions → New repository secret:

| Nome | Valor |
|---|---|
| `ILHA_KEYSTORE_BASE64` | conteúdo do arquivo `ilha-release.jks.base64` |
| `ILHA_KEYSTORE_PASSWORD` | senha da chave |
| `ILHA_KEY_ALIAS` | `ilha` |
| `ILHA_KEY_PASSWORD` | senha da chave |

Com os quatro cadastrados, o CI gera o APK assinado e **confere o SHA-256 acima**. Se a chave for outra, o build falha de propósito.

Sem os segredos o CI gera um APK de teste com chave descartável, que **não atualiza** por cima de uma instalação anterior.

## Cópia de segurança

Guarde o `.jks` e a senha em pelo menos dois lugares fora do GitHub (por exemplo, Drive e gerenciador de senhas). **Se a chave for perdida, não há como recuperar**: quem tem o app instalado precisará desinstalar e perder as configurações. O Android não aceita trocar a chave de um app já instalado.
