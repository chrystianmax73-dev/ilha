# Roteiro da Ilha

Registro do que foi decidido, do que está pendente e do que foi descoberto. Atualizado em 02/12/2026.

## Aprovado no protótipo (a construir no app)

- Carregador estilo iPhone: "Carregando 54%" com a bateria enchendo; depois vira compacto e some.
- Fones conectando: três anéis de bateria (esquerdo, direito, estojo). Fones desconectando: aviso curto.
- Carro conectando: ícone de carro e "Áudio pelo Bluetooth do carro".
- Detecção de fones e carro: pelo callback de dispositivos de áudio do Android, sem permissão extra. A **porcentagem** da bateria dos fones depende do aparelho e do fone; quando não houver, o aviso aparece sem ela.

## Decisões pendentes

1. **Várias atividades.** Hoje a ilha mostra uma por vez (ligação > mensagem > fones > carregador > música).
   - Opção A: até 3 atividades, uma na pílula e as outras alcançadas **deslizando de lado**, com pontinhos. Mais simples.
   - Opção B: 2 ao mesmo tempo, estilo Apple: uma na pílula e outra numa bolinha separada. Usa uma segunda janela de sobreposição.
   - Recomendado: começar pela A.
2. **Responder mensagens pela ilha.**
   - Opção A: respostas rápidas (botões prontos), sem teclado. Mais segura.
   - Opção B: digitar de verdade. A janela precisa aceitar teclado e fica com o foco enquanto se digita.
   - Regras: só se o app da mensagem oferecer o botão de resposta; nunca em apps de banco; "ocultar notificação original" desliga a resposta daquela mensagem.

## Descobertas

- Limites de referência (pesquisa de 02/12/2026): Dynamic Island da Apple mostra **até 2** atividades ao mesmo tempo. HyperOS 3 da Xiaomi: reportagens falam em **3 ilhas** coexistindo, sem confirmação oficial do número. O "70+" das notícias da Xiaomi é a quantidade de apps compatíveis, não de atividades simultâneas.
- **Resposta a mensagens funcionava no app antigo, no aparelho do dono** (Samsung S24 Ultra). Isso indica que a resposta direta é viável nesse aparelho. Ainda precisa ser testada nesta versão.
- Os apps de banco **deixaram de acusar** depois de trocar o app antigo (que usava serviço de acessibilidade) por esta versão (sem acessibilidade; janela removida sobre apps de banco).

## Corrigido

- Ligação tocando aparecia compacta e sem o botão Atender, porque o discador da Samsung não informa o tipo da chamada. Agora o estado vem do modo de áudio do telefone.
- Protótipo: ilha desalinhada da câmera em tela de celular e ícone fora do eixo do texto.

## Falta verificar em aparelho

- Ligação real: botão Atender e Recusar com o discador da Samsung.
- Alinhamento automático ao recorte da câmera do S24 Ultra.
- Desfoque real do fundo (experimental).

## Ideias futuras (cada uma exige desenhar no protótipo primeiro)

Pedido e corrida de app (progresso), download e upload, navegação do Maps, timer e cronômetro, gravação de tela. Dependem de como cada app monta a notificação.
