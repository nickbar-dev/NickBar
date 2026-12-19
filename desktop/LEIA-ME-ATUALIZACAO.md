# NickBar Desktop — tela cheia, letras e ranking

Extraia sobre a raiz do projeto NickBar (onde está gradlew.bat), substituindo os arquivos de desktop. O pacote é cumulativo em relação ao ZIP anterior e não modifica o Android nem inclui credenciais.

## Executar

```powershell
.\gradlew.bat -p desktop run
```

## Login Discord para o ranking online

No Supabase do ranking, abra Authentication > URL Configuration > Redirect URLs e acrescente:
```
http://127.0.0.1:43821/ranking-auth/callback/*
```
Mantenha o endereço de retorno do Android. Não altere a configuração do provedor Discord se ela já funciona no mobile.
A porta 43821 é usada apenas durante o login, vinculada ao endereço local 127.0.0.1. Não abra essa porta no roteador ou firewall para conexões externas.
O desktop lê as propriedades nickbarRankingUrl, nickbarRankingAuthUrl e nickbarRankingAuthKey do gradle.properties da raiz. Apenas a chave pública sb_publishable_ é aceita; nunca use service_role ou sb_secret_.
O login usa navegador e PKCE. Tokens ficam somente na memória nesta versão, portanto é necessário entrar novamente ao reabrir o app. Participação online começa desligada; o histórico local não é enviado retroativamente.

## Conferências

- F11, Esc, Alt+Tab, maximizar e restaurar. Trocar capa/letras/visualizador sem alternar a janela.
- Discord: título, artista/álbum, dados técnicos sem duplicação e progresso.
- Letras LRC simples, Enhanced LRC com timestamps por palavra, TTML, YAML e texto. Editar manualmente no painel ou menu da tela cheia. Salvar a letra e clicar numa linha sincronizada.
- O crédito LRCLIB aparece quando a origem do conteúdo salvo é identificada; letras antigas sem registro de origem não ganham crédito automaticamente.
- Ranking local: ouvir pelo menos 30 segundos (ou metade de uma faixa curta); pausar, procurar uma posição e repetir. O histórico começa com esta versão, pois o anterior guardava apenas a data da última escuta.
- Configurações: timer de pausa, retomar última posição (pausada), crossfade geral, marcadores de pico, visualizador expandido, backup e ranking.
- Testar o login em Ranking > Online. Ativar a participação voluntariamente antes de iniciar uma faixa, se desejado.

A compilação Kotlin/Compose e a execução no Windows não foram confirmadas no ambiente de desenvolvimento: download do Gradle indisponível. A parte Java foi compilada com stubs das dependências nativas, não substitui um teste de áudio completo.

## Atualização de fluidez, conta e segurança de áudio

Este pacote inclui todo o código-fonte do módulo desktop, preservando as mudanças anteriores.
O Android, os arquivos de música, o gradle.properties da raiz e as credenciais não são incluídos.

### Padrão de movimento do NickBar
- Usar animações sincronizadas ao relógio de quadros. O espectro é a referência de qualidade.
- Animar dimensões e posição, além da opacidade: após inatividade, cabeçalho e rodapé encolhem enquanto a área de conteúdo cresce e as letras se reposicionam.
- Redirecionar animações de rolagem em andamento sem saltos por evento de mouse. Respeitar o arraste e a configuração de animações.
- Os controles do player e os valores de tempo/volume interpolam visualmente; o valor de áudio é aplicado diretamente, sem aguardar a animação.
- Não presumir 160 FPS: a cadência efetiva depende do monitor, do sistema e da carga de renderização.

### Navegação
O visualizador e o equalizador foram movidos da lista de biblioteca para Ferramentas de áudio (ícone de ajustes no player) e para os controles de tela cheia. A página Conta abre pelo avatar no cabeçalho, também acessível nas configurações e no ranking online. O login anterior permanece baseado no Supabase. O avatar é lido do Discord, sem armazenar o token do provedor. O ranking online é opt-in e separado do histórico local. Nesta compilação a sessão ainda é mantida apenas em memória.
Stories oficiais: leitura de cartões de texto e imagem, sem publicar ou editar; ainda não reproduz áudio de stories.

### Atalhos
- Espaço: tocar/pausar (não captura a digitação em caixas de texto)
- Ctrl + seta esquerda/direita: faixa anterior/próxima
- Ctrl + seta cima/baixo: volume em passos de 5%
- Ctrl + Shift + S: embaralhar a ordem restante
- Ctrl + Shift + R: desligado / repetir fila / repetir faixa
- F11 e Esc: tela cheia
- Ctrl + +, Ctrl + −, Ctrl + 0: zoom

### Regressão do volume
O arquivo tests/AudioResumeCheck.java testa a saída com uma linha de áudio simulada e arquivo PCM gerado para o teste:
- volume 100%, pausar, volume 0%, retomar;
- nenhuma amostra não nula na nova saída;
- linha antiga nunca reinicia; a identidade da reprodução é preservada;
- pausa/retomada sem alteração de volume reutiliza a saída.
O teste Java passou no ambiente de desenvolvimento. O driver real do Windows ainda deve ser testado.
A compilação Kotlin/Compose segue pendente pois o ambiente não conseguiu baixar Gradle 8.13.

## Correções de janela, tema e configurações

- Tela cheia imersiva agora mantém um estado explícito, independente do estado nativo da janela. A janela sem bordas ocupa os limites do monitor sem solicitar fullscreen exclusivo. Ao voltar do Alt+Tab, somente se o modo imersivo estiver ativo, o retângulo pode ser corrigido. Nenhuma ação de foco abre a reprodução em tela cheia a partir da biblioteca.
- F11/Esc e o botão de saída utilizam a mesma ação. A troca entre capa, letra, visualizador e equalizador não recria a janela. A posição/tamanho anteriores e o estado maximizado são restaurados.
- Tema: valores RGB selecionados na paleta/HEX são preservados; o contraste do texto dentro dos botões primários é calculado separadamente.
- Cards comuns das músicas, artistas, álbuns, gêneros, playlists, ranking, stories, descobrir e perfil seguem fundo translúcido. Menus e diálogos permanecem legíveis.
- Configurações: busca por categorias e palavras-chave, sem exigir acentos; escala com valor central atualizado (clique para restaurar 100%); atalhos no final.
- Estúdio: crédito “Fornecido por PHY”. O HTML incluído no Android é a versão adaptada; a reformulação integral aguarda o HTML original.
- Corrigido import de clipToBounds em PlayerPolish.kt.

### Validação desta atualização
O teste Java headless BorderlessPresentationCheck passou: entrada/saída, volta do foco em tela cheia, biblioteca sem reentrada automática, restauração maximizada, alternância rápida, monitor com coordenadas negativas e janela minimizada. Utiliza uma porta simulada, não o gerenciador de janelas real do Windows.
A compilação Kotlin completa ainda depende do Gradle e do cache de dependências indisponíveis neste ambiente.

No Windows, teste primeiro:
1. Abra na biblioteca, Alt+Tab e retorne: deve continuar na mesma aba.
2. Abra capa em tela cheia, troque para visualizador/letras e Alt+Tab várias vezes: o player deve permanecer no modo escolhido.
3. Saia uma única vez via Esc, F11 ou botão; confirme o retorno à biblioteca e à geometria anterior, tanto maximizada como flutuante.
4. Repita com zoom de 80% e 140%, e com um monitor secundário se houver.
5. Use HEX #FF0000 e compare paleta, botões, título e controles; teste também azul, branco e roxo.
6. Pesquise “configuracoes”, “escala”, “letras”, “Discord”, “crossfade”, “atalhos” e limpe a pesquisa.

## Estúdio PHY — adaptação nativa para Windows

A interface foi reconstruída em Kotlin/Compose a partir do HTML original fornecido por PHY. O arquivo HTML original não foi modificado, nem incluído no ZIP. Crédito visível: **Fornecido por PHY**.

- Dois painéis responsivos, um de reprodução e outro de efeitos; em janelas estreitas são empilhados.
- A faixa atual da biblioteca aparece inicialmente no Estúdio, com opção de usar a posição atual ou adicionar arquivos locais a uma fila independente.
- Capa, título, artista, álbum, formato, bitrate, frequência de amostragem, canais, duração, waveform completa baseada em PCM e navegação por clique/arraste.
- Fila de prévia, reprodução, anterior/próxima, aleatório, repetição e loop A–B. A seleção do loop é para audição, não corta a exportação.
- Presets originais (Normal, Slowed + Reverb, Sped up, Vaporwave), com os mesmos parâmetros de velocidade, pitch, vinil, reverb, tamanho, brilho, graves e volume. Controles arredondados, cores da configuração global do NickBar, animação de capa, progresso e seleção de faixa.
- Espaço, N/P, S, L, M e setas funcionam no Estúdio. Marcação de A/B pelos botões. O sistema de temas independente e arrastar arquivos externos do HTML original não foram portados; o seletor nativo e o tema global do NickBar são usados.
- A prévia usa seu próprio AudioEngine; ao começar, pausa a reprodução principal. Ao navegar para fora do Estúdio, a prévia termina. O player normal não recebe os efeitos, e a fila de ensaio não altera playlists, ranking ou Rich Presence. O arquivo original não é alterado.
- A exportação WAV usa o mesmo filtro da prévia, grava primeiro em um temporário e não sobrescreve um destino existente. Pode ser cancelada.
- O processamento nativo usa FFmpeg (já integrado ao aplicativo). Pitch/tempo e reverb são adaptações dos algoritmos Web Audio originais, não equivalência exata; reverb nativo utiliza reflexões decrescentes e filtro de brilho. A prévia atualiza depois de ~220 ms sem mudanças no slider, reiniciando somente o decodificador de prévia na posição audível. Pode haver uma breve interrupção durante ajustes; ainda não é processamento DSP contínuo sem reinício.
- O teste StudioEffectsCheck executou FFmpeg de verdade sobre áudio sintético e confirmou waveform, duração normal, velocidade independente, efeito vinil/pitch/reverb e mudo. StudioPreviewCheck confirmou posição na escala de tempo da fonte, reinício de prévia sem alterar identidade e isolamento do motor principal, utilizando saída de áudio simulada. AudioResumeCheck e BorderlessPresentationCheck também passaram.
- Compilação Kotlin/Compose e execução visual/sonora do Estúdio no Windows não puderam ser verificadas neste ambiente.

### Testes manuais sugeridos
1. Reproduza uma faixa da biblioteca, abra Estúdio e use a faixa atual; ouvir prévia deve pausar o player normal.
2. Experimente cada preset, altere velocidade, pitch, reverb, tamanho e brilho; confirme que prévia e WAV têm efeitos compatíveis.
3. Marque A e B, procure posições na waveform, e teste aleatório/repetição e saída para a biblioteca.
4. Redimensione a janela e altere zoom (80%, 100%, 140%); confira controles sem cortes.

## Correção do glow das letras
- O efeito progressivo por cor e brilho acompanha a frase ativa também no LRC comum, com distribuição estimada proporcional ao tamanho das palavras, como no Android.
- Quando há timestamps por palavra (Enhanced LRC, TTML, YAML), eles continuam sendo usados; letras sem timestamp não recebem uma sincronização fictícia.
- A interpolação do progresso acompanha os quadros entre snapshots de reprodução (80 ms), e o gradiente percorre os trechos de texto mesmo quando uma frase quebra em mais de uma linha.
- A lógica é compartilhada pelo painel lateral e pelo modo imersivo; cliques para buscar a posição, rolagem, crédito LRCLIB e demais recursos foram mantidos.
- Validação visual e compilação Kotlin no Windows pendentes, devido à indisponibilidade do Gradle neste ambiente.

## Editores desktop — letras, etiquetas e mixagem

- Editor de letras com área multilinha de 310 dp, fonte monoespaçada e rolagem; a visualização de letras mantém o glow anterior.
- Etiquetas: novos campos de artista do álbum, compositor, ano/data, faixa, disco, BPM e comentário; capa à direita em janela larga. Apenas os campos modificados são gravados, em uma cópia validada antes de substituir o original. Alguns formatos podem rejeitar certos campos ou datas completas.
- Transição: formas de onda de três bandas calculadas pelo áudio real, visão geral da música e trecho detalhado por faixa. Clique ou arraste a visão geral; arraste o trecho detalhado horizontalmente para deslocar o ponto. Os tempos de início/fim são mostrados separadamente.
- Grade verde: mesmo estimador de autocorrelação e fase do Android, usando a envolvente de 10 ms dos primeiros seis minutos; BPM e fase são estimativas de andamento constante, não reconhecimento de downbeat nem detecção de mudanças de tempo. Quatro batidas por compasso são assumidas. Sem fase estimada, informe uma fase manual (por exemplo, a posição de uma batida em ms).
- Ajuste duração em segundos ou 1/2/4/8/16 compassos, quando couber nas duas faixas e no limite de 45 s de prévia. Ajuste a velocidade de entrada pelo BPM (limite 0,8×–1,25×), com opção de preservar tonalidade. As configurações de volume, EQ, filtro, efeito e loop anteriores continuam disponíveis.
- O popup vira uma coluna rolável em janelas estreitas. Os pontos escolhidos, BPM, e fases manuais são persistidos na transição; a grade estimada é recalculada ao reabrir.
- Testes locais: comparação textual do estimador com o Android, simulação matemática de limites e decodificação FFmpeg de sinal sintético. A compilação Kotlin/Compose não pôde ser executada porque o Gradle não está disponível offline; ainda é necessário testar a GUI no Windows.

## Rich Presence — capas online

- Configurações > Integrações > Discord Rich Presence > Buscar capas online (ativada por padrão quando você habilita Rich Presence; é possível desligar a busca separadamente).
- Busca pelo título, artista e álbum no MusicBrainz e Cover Art Archive, com nova busca pelo título e artista quando não encontra a edição específica; TheAudioDB fica como alternativa.
- A busca é feita fora da thread IPC. Há cache limitado a 96 entradas (12 h de acertos e 5 min de falhas), cancelamento de consultas antigas e intervalo de pelo menos 1,1 s entre consultas ao MusicBrainz.
- A URL pública da capa encontrada é enviada ao Discord sem alterar os timestamps da música. A logo permanece enquanto busca, ou se o catálogo não encontrar a capa/Discord rejeitar a imagem.
- Dados técnicos no Rich Presence: FLAC | 44,1 kHz | 959 kbps | Estéreo (a representação dentro do player permanece inalterada).
- A consulta usa somente metadados da faixa; não envia caminho, arquivo local ou imagem incorporada a um servidor. Não é necessário criar nova credencial.
- Verificação local: revisão do código e integridade do pacote. O Gradle não pôde ser baixado; a compilação e a exibição das capas pelo cliente Discord Windows ainda precisam de teste.

## Tela cheia — letras e visualizador juntos

- Abra Letras ou Visualizador em tela cheia e clique no botão do outro. Os dois ficam ativos, lado a lado (letras inicialmente à esquerda); em janela estreita, ficam empilhados.
- A seta dupla do cabeçalho troca os lados/posições, sem recriar os dois painéis. O modo respeita a preferência de animações.
- Clique novamente em Letras para deixar apenas o visualizador, ou em Visualizador para deixar apenas a letra em tela cheia. Capa e equalizador continuam independentes.
- O modo duplo usa os modos de barras e espectrograma já existentes. O glow e a sincronização das letras são preservados.
- Com a opção de ocultação automática habilitada, controles, cabeçalhos e cursor desaparecem após o período configurado; título e artista continuam visíveis. Dados técnicos reaparecem com os controles.
- Movimento, clique, rolagem ou teclado reexibem os controles. O cursor fica normal se houver modal, perda de foco, fila aberta ou se sair da tela cheia. Se o sistema não aceitar um cursor transparente, o cursor padrão é preservado.
- Teste: F11 > Visualizador > Letras; aguarde a inatividade, mova o mouse, troque os lados e desative um painel. Repita com espectrograma, janela estreita e Alt+Tab.
- Verificação local: revisão do fluxo de modos e integridade do arquivo. Compilação Kotlin/Compose e comportamento visual no Windows não foram confirmados porque o wrapper do Gradle não pôde ser baixado.

## Animação e redimensionamento da janela

- O modo imersivo (F11 ou botão de tela cheia do player) desativa o redimensionamento da janela. Esc volta ao tamanho/posição anterior e reativa o redimensionamento.
- Da janela flutuante ao modo imersivo e de volta, os limites são interpolados em aproximadamente 290 ms, com desaceleração suave. O botão normal de maximizar/restaurar também anima os limites, respeita a área de trabalho e termina no estado nativo do Windows.
- A opção de animações da interface controla ambas as transições. O caminho entre maximizada e imersiva é direto para preservar a restauração do estado nativo e evitar conflitos de bordas com o Windows.
- A lógica protege a geometria original durante uma animação, evita encaixe prematuro ao trocar de foco e permite inverter a transição. A reprodução não é reiniciada.
- Teste Java de geometria: aprovado (inclui Alt+Tab simulado, monitor secundário, restauração normal/maximizada, animações, inversão de destino e desligamento de animações). A compilação Kotlin/Compose e o comportamento da janela real no Windows ainda não foram validados neste ambiente.

## Editor de transição horizontal

- Os diálogos largos não usam mais o limite padrão de largura do Compose. A largura é limitada pela área disponível na janela, com margem, até 1350 dp no editor de transição.
- Em espaço útil de pelo menos 690 dp, as duas waveforms, visão geral e compassos ficam à esquerda; predefinições, volume, EQ, filtro, efeito, loop, duração, BPM e fase ficam à direita. Cada coluna tem sua própria rolagem. Em janela realmente estreita, o layout passa para uma coluna.
- Os pontos de saída e entrada continuam arrastáveis, com encaixe opcional na grade. Os gráficos continuam usando as curvas e análise existentes; não houve mudança no motor de mixagem.
- Teste no Windows: maximize a janela, abra uma playlist com duas faixas e clique em Editar transição. As duas colunas devem aparecer de imediato. Mude uma predefinição, arraste a waveform, escolha compassos e role os ajustes de ritmo sem deslocar a coluna de waveforms. Confira também em janela menor e com escala de interface diferente.
- O Gradle não pôde baixar sua distribuição neste ambiente; a compilação Kotlin e a execução visual precisam ser confirmadas no Windows.

## Grade rítmica unificada (desktop)

O editor mantém o layout horizontal, agora com as waveforms desenhadas numa mesma área e duas fileiras de marcadores verdes na faixa central. A fileira superior corresponde à saída; a inferior, à entrada. Pares temporalmente próximos (até 35 ms reais, com limite proporcional ao período da batida) ficam em verde claro e são conectados. Velocidades diferentes e loops são considerados no mesmo eixo temporal.

- **Alinhar batidas** iguala os BPM efetivos ajustando as velocidades das duas músicas dentro de 0,80–1,25×, e encaixa os dois pontos de transição na grade estimada. Se os BPM estiverem fora dos limites, não força uma sincronização incorreta.
- **Encaixar na grade de batidas** começa desligado para preservar os pontos existentes; ao ligar, encaixa os pontos e novos arrastes no final do gesto. Sem encaixe, o movimento é livre.
- BPM e fase vêm da mesma estimativa já portada do Android. São editáveis. Os controles ½×/2× corrigem ambiguidades comuns da estimativa. Sem BPM ou fase conhecidos, não são inventados marcadores. Não se presume detecção de início real de compasso.
- **Mostrar faixas completas** abre as visões gerais para localizar trechos distantes. A grade central permanece na mesma posição. A fase estimada ou manual é persistida quando salva.
- Teste Java independente: `tests/BeatTimelineCheck.java` (comparação temporal, velocidades, deslocamento, loop, ausência de grade, limites de tempo). Rodou com sucesso neste ambiente. A compilação Kotlin/Compose e a renderização no Windows ainda precisam ser verificadas (Gradle indisponível).

## Velocidade, Rich Presence e eficiência

- O botão de velocidade (por exemplo, 1×) está no rodapé do player, no topo do player imersivo e em Configurações > Reprodução. Escolha 0,50–2,00×, em passos de 0,05×, e aplique. O FFmpeg usa atempo, preservando a tonalidade; o novo decoder retoma a posição de origem audível, mantendo pausa e identificador da reprodução. A velocidade escolhida é persistida; 1× restaura a reprodução normal.
- Crossfade e mixagens personalizadas ficam suspensos durante a velocidade global diferente de 1× (os planos têm velocidades próprias). Voltar a 1× permite usar as transições novamente. A preparação automática ocorre somente durante a reprodução, até 45 segundos antes da transição, evitando manter grandes buffers a faixa inteira; quando não conseguir preparar a tempo, usa reprodução normal.
- Rich Presence mantém a capa online, mas o clique em qualquer capa aponta para https://nickbar-dev.github.io/. A marca própria do NickBar é usada como pequeno emblema junto da capa quando o RPC aceita; se a atividade for rejeitada, tenta novamente sem emblema, antes do fallback de capa. O título do cartão e o ícone ao lado de “Ouvindo” são responsabilidade do Discord. A duração do Presence considera a velocidade.
- O FFT é alocado e executado sob demanda quando um visualizador está aberto e a janela tem foco; a visualização desacelera quando pausada e em silêncio. A animação de fundo e as ondas do rodapé param quando a janela perde foco ou é minimizada. As miniaturas são limitadas a 160 px e 48 itens em cache, com no máximo duas decodificações em paralelo; capas grandes e wallpaper também têm limites de decodificação corrigidos. A leitura de estado de reprodução desacelera em segundo plano ou quando parado. O processamento de EQ neutro evita trabalho desnecessário. Essas alterações não definem um teto artificial de heap.
- Testes Java com FFmpeg real e saída de áudio simulada: PlaybackRateCheck, AudioResumeCheck, StudioPreviewCheck e StudioEffectsCheck passaram. Compilação do Kotlin/Compose e renderização no Windows pendentes devido ao Gradle indisponível.

### Como medir o consumo real

Na raiz do NickBar, gere a distribuição portátil:
```powershell
.\gradlew.bat -p desktop createDistributable
.\gradlew.bat --stop
explorer .\desktop\build\compose\binaries\main\app\
```
Feche o Android Studio, abra NickBar.exe na pasta da distribuição (sem mover somente o executável) e use o Gerenciador de Tarefas. Compare o grupo do NickBar e seus processos auxiliares, incluindo FFmpeg, em três situações: parado após um minuto; tocando com biblioteca aberta; tocando com visualizador em tela cheia. Anote RAM e CPU após estabilizar; compare mesmas faixas e condições. Não confunda o processo do IDE, o daemon Gradle ou o Discord com a memória do player. Não é possível prometer 36 MB por se tratar de JVM/Compose/Skia em vez de um player nativo.

## Velocidade no player e tema completo pela capa

- Velocidade: botão com velocímetro e valor atual (1×, 1,25× etc.), ao lado dos controles de reprodução, tanto na biblioteca quanto na tela cheia. Abre o mesmo menu de 0,5× a 2×, com presets, restaurar e aplicar; não há mais ajuste duplicado em Configurações.
- Configurações > Player em tela cheia > Tema completo pela capa (desativado inicialmente). Quando ativo, a paleta da capa local define as cores de fundo, superfícies, texto, destaque das letras, barra, controles, visualizador, espectrograma, equalizador, fila e partículas. A transição acompanha a preferência de animações. Capas em tons de cinza usam uma paleta neutra.
- A opção anterior de cores da capa no fundo permanece independente; o tema completo tem prioridade sobre ela. A biblioteca mantém a cor manual. Faixas sem capa utilizam o tema habitual.
- Extração local por amostragem limitada, com seleção de matizes dominantes e contraste ajustado, sem novas consultas de rede nem processamento por quadro da capa.
- Teste Java ArtworkPaletteCheck aprovado para 72 matizes, capas monocromáticas, transparentes, multicoloridas e contraste. A compilação Kotlin/Compose não foi confirmada: o Gradle 8.13 não pôde ser baixado neste ambiente.

Teste no Windows: alterar a velocidade na biblioteca e na tela cheia; abrir o menu e aguardar mais de 3 segundos (ele deve manter os controles visíveis); ativar Tema completo pela capa e alternar entre músicas com capas vermelhas, azuis e monocromáticas; abrir letras, visualizador, modo duplo, equalizador e fila; desativar a opção e verificar o retorno ao tema manual.

## Ajuste fino de velocidade e pitch
- As predefinições animam a bolinha e a parte preenchida do slider em 100 ms, se animações estiverem habilitadas. O controle mantém a faixa 0,5×–2× e passos de 0,05×.
- No pop-up, “Pitch acompanha a velocidade” (inicialmente desligado) permite aumentar ou reduzir a tonalidade junto com a velocidade. Desligado, o motor preserva o pitch com atempo; ligado, usa reamostragem FFmpeg. Clique em Aplicar para confirmar ambos de uma vez; a preferência é salva. Restaurar volta a 1× sem mudar a preferência de pitch.
- Removido o texto de explicação do pop-up. A restrição das mixagens a 1× permanece. Não foi alterado o motor separado do Estúdio.
- Testes Java: PlaybackPitchCheck (18 combinações de velocidades, pitch e taxas de amostragem com FFmpeg real, verificação de frequência e duração, troca pausada, identidade da reprodução), PlaybackRateCheck e AudioResumeCheck passaram com saída simulada. Não foi possível compilar Kotlin/Compose por indisponibilidade da rede para baixar Gradle; teste o pop-up no Windows.

## Estúdio em tempo real e edição numérica
- Abra Ferramentas de áudio > Estúdio na barra inferior ou o ícone de ajustes na tela cheia. Este painel atua sobre a reprodução principal, sem criar outra fila, duplicar capa ou parar a música para abrir o editor. Ajustes adicionais permanecem ativos ao trocar de tela ou faixa durante a sessão; Restaurar efeitos os desativa. Velocidade e vínculo do pitch são compartilhados com o pop-up de velocidade e continuam salvos entre sessões. Os demais efeitos são temporários.
- Estúdio + Visualizador é a única combinação dupla admitida para o Estúdio; o ícone de troca inverte os painéis animadamente. A fila não é mostrada junto do Estúdio. Letras + Visualizador permanece disponível.
- Os controles do Estúdio independente e do player compartilham a interface: clique no número para digitar (vírgula ou ponto), confirme com Enter ou ✓, cancele com Esc ou X. Botões −/+ dão passos de 0,01×, 0,5 st, 1%, 0,5 s, 0,1 kHz, 0,5 dB ou 1% conforme o controle. A entrada manual aceita a precisão exibida no campo. Sliders animados respeitam a configuração de animações.
- No editor independente, os cards de música e ajustes têm áreas de rolagem próprias quando dispostos lado a lado. Em janelas estreitas continuam empilhados com rolagem comum.
- Efeitos ao vivo: o FFmpeg é reconfigurado após 160 ms de estabilidade do controle, retomando a posição audível e mantendo a identidade da reprodução, pausa, letras, ranking e Rich Presence. Pode haver uma breve interrupção durante a troca do filtro. Não é DSP contínuo sem reinicialização. Mixagens pré-renderizadas ficam suspensas enquanto houver efeitos adicionais ativos ou velocidade diferente de 1×. O reverb ao vivo é limitado à duração da música; a exportação independente preserva a cauda do reverb.
- Discord: removido o emblema pequeno que sobrepunha a capa. A imagem principal, links e metadados permanecem. Para cadastrar o favicon no ícone da aplicação, veja desktop/discord/LEIA-ME.md. O posicionamento do cabeçalho é responsabilidade do cliente Discord.

Validação: LiveStudioCheck, PlaybackPitchCheck, PlaybackRateCheck, StudioEffectsCheck, StudioPreviewCheck e AudioResumeCheck passaram com FFmpeg real e saída de som simulada. Gradle 8.13 não pôde ser obtido, portanto a compilação Kotlin e a interface Windows precisam de confirmação no computador do usuário.
