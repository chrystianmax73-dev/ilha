# Ilha

Uma "ilha" no topo da tela do Android, no estilo da Dynamic Island, escrita em Kotlin. Hoje ela mostra chamadas: aparece quando uma ligação chega, com botões de atender e recusar.

## O que ela faz e o que não faz

- **Horizontal:** a ilha some quando a tela está deitada (vídeo, jogo). Para isso a janela é removida, não só escondida.
- **Atender e recusar:** lê a notificação de chamada do discador e usa os botões dela. Se o discador não tiver botões, usa `TelecomManager` (permissão "Atender chamadas").
- **Apps de banco:** a ilha não usa serviço de acessibilidade, que é o que os bancos mais acusam. Ela também não fica na tela fora de chamadas, e some sobre apps de banco. Isso **reduz** o risco, mas não dá para garantir que todo banco aceite um app com permissão de sobreposição. Quem decide é o banco.
- **Privacidade:** o app não pede permissão de internet. Nada sai do aparelho.

## Como instalar

1. Na aba **Actions** do GitHub, abra a última execução verde e baixe `ilha-debug-apk`.
2. Instale o `app-debug.apk` (permita "instalar apps desconhecidos").
3. Abra o app e conceda as permissões da tela. Use "Simular ligação" para testar.

## Estrutura

- `core/`: regras puras em Kotlin, com testes (`./gradlew :core:test`). Quando esconder, quais apps são de banco, qual botão de chamada é qual.
- `app/`: o app Android (janela sobreposta, leitor de notificações, tela de configuração).

## Desenvolver

Android Studio abre o projeto direto. Sem SDK instalado, o Gradle só carrega o `:core`.
