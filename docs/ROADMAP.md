# Roteiro da Ilha

Registro do que foi decidido, do que está pendente e do que foi descoberto. Atualizado em 02/12/2026.

## Aprovado no protótipo (a construir no app)

- Carregador estilo iPhone: "Carregando 54%" com a bateria enchendo; depois vira compacto e some.
- Fones conectando: três anéis de bateria (esquerdo, direito, estojo). Fones desconectando: aviso curto.
- Carro conectando: ícone de carro e "Áudio pelo Bluetooth do carro".
- Detecção de fones e carro: pelo callback de dispositivos de áudio do Android, sem permissão extra. A **porcentagem** da bateria dos fones depende do aparelho e do fone; quando não houver, o aviso aparece sem ela.

## Decisões tomadas (02/12/2026)

1. **Até 3 atividades ao mesmo tempo**, trocando por **gesto de deslizar de lado, sem pontinhos** (decisão de 02/12: os pontinhos saíram). A Apple mostra 2; aqui são 3. A de maior prioridade fica na frente.
2. **Responder pela ilha**: ao segurar a mensagem, aparecem respostas rápidas (editáveis, três por padrão) **e um campo para digitar, com botão de enviar**. Regras: só em apps que oferecem resposta na notificação, nunca em apps de banco, e "ocultar notificação original" desliga a resposta daquela mensagem.
3. **Contador de mensagens**: várias mensagens do mesmo contato viram "Mãe 3". Conversas diferentes entram na fila das 3 atividades.
4. **Ícone do app de origem** em cada aviso (WhatsApp, Instagram, iFood etc.): no app real vem do próprio app instalado, lido pelo nome do pacote. Exige declarar `<queries>` no manifesto para o Android deixar ver os apps instalados.
5. **Novos tipos de atividade** (no protótipo, ainda não no app): pedido a caminho, motorista chegando, download e upload, navegação, timer, cronômetro e gravação de tela. Dependem de como o app emissor monta a notificação.

6. **Estojo dos fones**: animação ao abrir o estojo (tampa abre, fones sobem, anéis de bateria enchem), inspirada no aviso da Apple. Detectar a abertura do estojo no Android só é possível para **AirPods**, lendo os sinais Bluetooth LE que eles emitem (contador de abertura da tampa e bateria esquerda, direita e estojo). Exige permissão de Bluetooth e localização, usa bateria ao escutar e o formato não é oficial. **O fone do usuário é AirPods Pro, então a detecção é viável.** A animação do estojo abre por uma dobradiça atrás (a tampa levanta pela frente e inclina para trás), depois sobem os fones e enchem os anéis de bateria.
7. **Como a ilha sabe que um app é o iFood ou o 99 Food**: pelo nome do pacote que publicou a notificação, com uma lista de apps conhecidos e o usuário podendo acrescentar outros. Os textos de cada app (tempo restante, etapa do pedido) precisam ser lidos caso a caso. Proposta: um **registro de diagnóstico local** que guarda, só no aparelho, os campos das notificações de um app para eu ajustar a leitura.

Ordem de construção no app, depois da aprovação do protótipo: fila de 3 com deslizar → contador, respostas rápidas e campo de digitação → ícones dos apps → animação do estojo → tipos novos, um por vez.

## Descobertas

- Limites de referência (pesquisa de 02/12/2026): Dynamic Island da Apple mostra **até 2** atividades ao mesmo tempo. HyperOS 3 da Xiaomi: reportagens falam em **3 ilhas** coexistindo, sem confirmação oficial do número. O "70+" das notícias da Xiaomi é a quantidade de apps compatíveis, não de atividades simultâneas.
- **Resposta a mensagens funcionava no app antigo, no aparelho do dono** (Samsung S24 Ultra). Isso indica que a resposta direta é viável nesse aparelho. Ainda precisa ser testada nesta versão.
- Os apps de banco **deixaram de acusar** depois de trocar o app antigo (que usava serviço de acessibilidade) por esta versão (sem acessibilidade; janela removida sobre apps de banco).

## Corrigido

- Fechamento da ilha: a mola passava do ponto e uma janela preta ficava parada antes de sumir de uma vez. Agora encolhe até o tamanho do furo, sem sobra, e desvanece (medido: nunca fica menor que o furo).
- Vidro mais opaco por padrão (86%): o texto da tela de trás aparecia pelo aviso.
- Ligação tocando aparecia compacta e sem o botão Atender, porque o discador da Samsung não informa o tipo da chamada. Agora o estado vem do modo de áudio do telefone.
- Protótipo: ilha desalinhada da câmera em tela de celular e ícone fora do eixo do texto.

## Falta verificar em aparelho

- Ligação real: botão Atender e Recusar com o discador da Samsung.
- Alinhamento automático ao recorte da câmera do S24 Ultra.
- Desfoque real do fundo (experimental).

## Ideias futuras (cada uma exige desenhar no protótipo primeiro)

Pedido e corrida de app (progresso), download e upload, navegação do Maps, timer e cronômetro, gravação de tela. Dependem de como cada app monta a notificação.


## Construído no app (02/12/2026)

Na ordem do roteiro, cada etapa com CI verde e APK assinado:

1. **Fila de até 3 atividades com deslizar**, sem pontinhos. A escolha do usuário vale por 12 s.
2. **Responder pela ilha**: respostas rápidas (3, editáveis) e campo para digitar, pelo botão "Responder" do próprio app da mensagem. Desligado com "ocultar notificação original".
3. **Ícone de cada app** e **contador** de mensagens seguidas.
4. **Estojo dos AirPods Pro**: escuta Bluetooth só com a tela ligada, com a animação da caixinha abrindo. O formato do sinal não é documentado pela Apple e **não foi conferido com AirPods reais**: o registro mostra o que o Bluetooth ouviu.
5. **Tipos novos**, detectados pelo que a notificação mostra (relógio, barra de progresso, categoria de navegação, tempo de chegada), sem receita por app: timer e cronômetro, download e upload, navegação, pedido e corrida.

Ainda não verificado em aparelho: tudo acima. O registro de diagnóstico (Diagnóstico → Ver registro das notificações) é a ferramenta para acertar o que não passar.

## Em avaliação no protótipo (02/12/2026, depois do teste do usuário)

Ainda **não** construído no app. Só será construído depois que o usuário aprovar o protótipo.

- **Responder:** sem aviso de "Resposta enviada". Ao enviar, a ilha só fecha, suavemente.
- **Configurações:** uma única opção, "Responder pela ilha (quando o app permitir)". A caixinha de resposta e os botões prontos aparecem sozinhos nos apps que permitem. Os textos das respostas continuam editáveis.
- **Música, toque rápido:** toque rápido na ilha pausa e retoma; segurar expande.
- **Música, expandida:** barra de progresso da faixa com tempo decorrido e restante (toque para mudar a posição), capa que "respira" enquanto toca e encolhe ao pausar, ícone de tocar e pausar que se transforma, e troca de faixa com deslize.
- **Música, pausada:** a ilha fica fixa um tempo (8 s), depois vira um **botão redondo ao lado da pílula**, com a capa e um anel de progresso. Um toque nele retoma. Fica por 3 minutos (ajustável); segurar o botão o remove.
  - No app isso será uma segunda janela de sobreposição, sujeita às mesmas regras de sumir na horizontal e sobre apps de banco.


## Construído em 02/12/2026 (aprovado pelo usuário)

- Música: toque rápido pausa e retoma; pausada, a ilha fica fixa e vira um botão redondo ao lado (segunda janela); barra de progresso da faixa com seek, cor tirada da capa e animações. Regras de tempo e posição no core (94 testes).
- Fones e carro: só títulos curtos ("Fones conectados", "Fones desconectados"), sem o nome técnico do aparelho nem segunda linha.
- Responder pela ilha: uma só opção; ao enviar, a ilha só fecha, sem aviso. A busca do botão de responder agora olha quatro lugares e o diagnóstico diz por que um app não ofereceu (investigação das mensagens de grupo do WhatsApp, ainda não confirmada em aparelho).
- Diagnóstico escondido atrás do modo desenvolvedor (tocar sete vezes no nome do app).

## Em avaliação no protótipo (depois do teste de 02/12/2026)

Ainda **não** construído no app.

- **Barra de progresso da música**, três estilos (brilho, onda, colunas), todos com a cor da capa e um brilho de fundo tingido por ela. A altura das colunas é decorativa: o Android não entrega o som.
- **Capa animada (Canvas do Spotify): não dá.** O Android só entrega uma imagem estática da capa. O movimento vem de efeitos feitos a partir dela.
- **Ícones do sistema na barra de status:** a pílula com ícone e nome cobre os ícones de notificação do sistema (a Samsung os desenha acima da ilha e não dá para escondê-los). Medido no simulador: com 3 ícones e o chip de mídia, os ícones chegam a 156 dp do canto e a pílula começa em 126 dp (encosta 30 dp); só com o ícone ela começa em 164 dp (folga de 8 dp). Duas saídas, combináveis: limitar os ícones nas configurações do sistema e/ou o compacto só com o ícone, com o nome ao expandir.

## Aprovado em 2026-12-02
- Barra de progresso da música em **colunas** (cor da capa).
- Pílula compacta de mensagem **só com o ícone** (nome aparece ao expandir; contador à direita).
- Correção: pílula voltando após a animação de saída ficava vazia/transparente (música pausada ↔ bolha).
- Capa via URI `content://`/`file://` quando o player não envia bitmap (sem rede).
- Toque na pílula de música abre o painel (antes: play/pause). Segurar na pílula pequena = play/pause. Arrastar para baixo abre, para cima fecha.
- Mensagem: toque curto expande (segundo toque abre o app); toque longo expande e já abre o teclado para responder.
- Nome do remetente voltou ao lado do ícone na pílula compacta de mensagem (cortado pelo limite de largura).
- Mensagens saem da pílula no tempo configurado mas ficam 5 min na fila: arrastar para os lados na música as traz de volta.
- Música: 'nada tocando' só vale depois de 0,8 s (evita fechar e reabrir a janela a cada troca de faixa do YouTube Music).
