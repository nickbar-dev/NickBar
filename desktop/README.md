# NickBar Desktop — versão experimental 0.3

O Android e o desktop permanecem em builds separados no mesmo repositório.
O código Android, seus recursos, SDK e configurações versionadas foram preservados.

## Executar no Windows x64

1. Abra a pasta NickBar que contém gradlew.bat e a pasta desktop.
2. Utilize a JBR/JDK 21 que já está configurada.
3. Execute em PowerShell, sem precisar instalar Gradle globalmente:

    .\gradlew.bat -p desktop run

A primeira execução baixa as dependências Compose, JavaCPP, FFmpeg e jaudiotagger.
O FFmpeg embarcado é experimental; se falhar, o motor tenta FFmpeg no PATH e
por último Java Sound para PCM. A saída inicial é PCM estéreo 44,1 kHz/16 bits,
não bit-perfect. O terminal contém detalhes de erros de decodificação.

## Recursos desta versão de desenvolvimento

- Biblioteca local com busca, ordenação, capas incorporadas e agrupamento por artistas, álbuns e gêneros.
- Playlists locais persistidas em JSON, criação, renomeação, exclusão, inclusão e ordenação de músicas.
- Player com fila, avanço automático, repetição de fila, embaralhamento na próxima fila, volume, busca temporal, barra ondulada.
- Editor de transição com o modelo MixPlan compartilhado com Android: pontos de entrada/saída,
  curvas, EQ, filtros, efeitos, repetição de trecho, BPM estimado/manual, velocidade e prévia WAV.
- Preparação antecipada e aplicação de transições salvas durante a playlist; se a preparação falhar ou o
  ponto já tiver passado, toca normalmente. O handoff reinicia o decodificador e pode ter pequena pausa.
- Visualizador de bandas aproximadas de PCM, espectrograma, tela cheia com controles temporários e Escape.
- Equalizador de três bandas no PCM.
- Letras locais e LRC sincronizado por linha, busca explícita LRCLIB; edição em sidecar separado.
- Edição de etiquetas e capa através de cópia temporária, verificação e troca atômica.
- Estúdio nativo: velocidade, pitch, graves e agudos exportados em WAV, sem sobrescrever arquivos.
- Configurações de cor personalizável, wallpaper e opacidade, verificação manual de releases GitHub.
- Descobrir: pesquisa pública SoundCloud via worker existente e Audius; abre resultados no serviço.
- Ranking público e stories oficiais em texto (sem conta administradora).
- Rich Presence experimental via IPC local do Discord no Windows, opt-in/off por padrão;
  envia título, artista e timestamps, logo e link do NickBar, limpa em pausa/desativação.
  Não utiliza token de usuário ou credenciais de administrador.

## Limites importantes

O Android não foi alterado. O desktop NÃO é uma versão final com paridade integral:
a faixa de análise de BPM é limitada aos trechos analisados e a grade representa espaçamento
estimado, não downbeats verificados. O EQ tem três bandas e os filtros/efeitos são implementação
desktop própria. A prévia de mixagem usa render PCM temporário; ainda não é engine DJ gapless.
O Estúdio HTML original está incluído como recurso, mas ainda não está integrado à interface;
o Estúdio nativo funciona por exportação, sem prévia em tempo real.
A reprodução interna online e autenticação/conta do ranking, publicação, likes e mídia dos
stories, edição de letras por palavra, integração Discord SDK oficial Windows e capas remotas
do Discord não estão implementados. A verificação GitHub abre a release pública, não instala
atualizações. Os endpoints de leitura usam somente origens públicas extraídas de gradle.properties.
Não são exportadas senhas administrativas nem chave Supabase para o desktop.

## Validação

O download do Gradle neste ambiente falhou por DNS/rede. A compilação Compose e as
dependências nativas precisam rodar no Windows. Foi feita verificação estrutural e de
sintaxe Java usando entradas JavaCPP simuladas; testes de PCM usam FFmpeg local.
O instalador ainda não é recomendado para publicação. Após validação:

    .\gradlew.bat -p desktop packageExe

Antes de publicar, revisar segurança do backend, compatibilidade/licenças e distribuição
do FFmpeg (https://ffmpeg.org/legal.html), JavaCPP e SDK do Discord.
O ZIP mantém o SDK Android enviado pelo proprietário; não redistribua o SDK publicamente
sem verificar os termos de distribuição.
