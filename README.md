# NickBar

O NickBar é um reprodutor de músicas locais para Android e Windows, com biblioteca offline, letras sincronizadas, visualizadores de áudio, personalização da interface e integração opcional com o Discord. Cada plataforma possui sua própria interface, distribuição e numeração de versões.

[Site oficial](https://nickbar-dev.github.io/) · [Ranking da comunidade](https://nickbar-dev.github.io/ranking.html) · [Discord da comunidade](https://discord.gg/uarXEFwGvX) · [Histórico de versões](https://github.com/nickbar-dev/NickBar/releases)

## Downloads

| Plataforma | Requisitos | Download |
| --- | --- | --- |
| Android | Android 11 ou superior | [Última versão Android (APK)](https://github.com/nickbar-dev/NickBar/releases/latest) |
| Windows — instalador | Windows 10/11, x64 | [NickBar Desktop v0.1.0 (.exe)](https://github.com/nickbar-dev/NickBar/releases/download/desktop-v0.1.0/NickBar-Desktop-0.1.0-Windows-x64-Setup.exe) |
| Windows — portátil | Windows 10/11, x64 | [NickBar Desktop v0.1.0 (.zip)](https://github.com/nickbar-dev/NickBar/releases/download/desktop-v0.1.0/NickBar-Desktop-0.1.0-Windows-x64-Portable.zip) |

[Notas da versão Desktop v0.1.0](https://github.com/nickbar-dev/NickBar/releases/tag/desktop-v0.1.0)

O instalador é recomendado para uso normal. A distribuição portátil inclui o ambiente Java necessário e não exige instalação separada. Os arquivos **Source code** gerados pelo GitHub contêm o código-fonte, não o aplicativo portátil.

## Capturas de tela

[Veja as telas do NickBar no site oficial](https://nickbar-dev.github.io/#capturas).

## Instalação e atualizações

### Android

O NickBar requer **Android 11 ou superior**.

1. Abra a [última release](https://github.com/nickbar-dev/NickBar/releases/latest) e baixe o arquivo `.apk` em **Assets**.
2. Abra o APK e confirme a instalação. Se o Android pedir autorização, permita a instalação pela fonte usada para abrir o arquivo.
3. No NickBar, permita o acesso à biblioteca de áudio ou selecione suas pastas em **Configurações → Biblioteca**.

O atualizador interno está disponível a partir da **v0.1.6**. A verificação automática pode mostrar as novidades ao abrir o app. Você também pode verificar manualmente em **Configurações → Sobre o NickBar → Verificar atualizações**. O Android pede confirmação antes de instalar o APK baixado.

Se o atualizador interno apontar para o endereço antigo do GitHub, baixe o APK pela página de Releases e instale por cima da versão anterior, com a mesma assinatura, para preservar os dados do app.

### Windows

1. Baixe o instalador na tabela acima e siga as instruções do assistente. Escolha o idioma e, opcionalmente, a criação de um atalho na área de trabalho.
2. Para usar a versão portátil, extraia o ZIP inteiro para uma pasta e execute `NickBar.exe`. Mantenha as bibliotecas e o runtime junto do executável.
3. Abra a biblioteca do NickBar e selecione a pasta de músicas.

A versão instalada e a portátil usam o mesmo armazenamento local de preferências e dados do Desktop; portátil aqui significa que não há necessidade de instalação, não que os dados sejam gravados exclusivamente na pasta do executável.

As versões Android e Desktop são lançadas separadamente. Para atualizar o Windows, consulte a release com a tag `desktop-vX.Y.Z` e baixe a distribuição correspondente. O instalador não possui assinatura Authenticode nesta primeira release; preserve as verificações de segurança do Windows e baixe somente pelos canais oficiais.

## Recursos do NickBar Desktop

- Biblioteca musical por músicas, artistas, álbuns, gêneros e playlists.
- Player imersivo com letras sincronizadas, visualizador de frequências, espectrograma e equalizador.
- Ajuste de velocidade e tonalidade, temas personalizáveis e cores derivadas das capas.
- Estúdio de efeitos em tempo real, desenvolvido em colaboração com PHY, e exportação de áudio.
- Editor de etiquetas e capas; editor de transições de playlists com formas de onda, estimativa de BPM e alinhamento de batidas.
- Discord Rich Presence, ranking local e participação opcional no ranking online.
- Interface em português, inglês, espanhol e francês.

Os recursos e os caminhos das configurações podem variar entre as plataformas. A documentação de uso abaixo descreve principalmente o Android. Consulte também o [guia de desenvolvimento Desktop](desktop/README.md).

## Ranking e conta (Android)

- **Mais escutadas no aparelho.** A contagem local mostra quais faixas você mais ouve, com pódio e uma lista numerada. A contagem começou na v0.1.6.
- **Ranking da comunidade.** O [ranking público](https://nickbar-dev.github.io/ranking.html) mostra títulos, artistas e totais de reprodução dos **últimos 30 dias**. A consulta é aberta a visitantes.

Para contribuir com o ranking, abra **Configurações → Conta e ranking**, entre com Discord e ative **Participar do ranking**. O cartão mostra o perfil conectado. As escutas elegíveis são enviadas enquanto o app tem conexão, e o Discord pode ficar fechado durante a reprodução.

Desative a participação para interromper novos envios. A opção **Excluir conta do NickBar** remove a conta do ranking e as escutas enviadas. Seu histórico local, seus arquivos e sua conta do Discord ficam no lugar.

## Recursos do NickBar Android

- **Biblioteca local.** Selecione até três pastas, busque faixas e salve a ordem da biblioteca. Compare possíveis duplicatas e edite etiquetas e capas nos formatos compatíveis. Crie playlists manuais ou inteligentes.
- **Reprodução.** Organize a fila, ajuste a velocidade até 2× e escolha se o tom acompanha a velocidade. Use ReplayGain, temporizador de sono, repetição A–B e crossfade nas playlists compatíveis.
- **Áudio e visualização.** Equalizador por bandas com predefinições e perfis por saída de áudio. O player oferece barras de frequência, espectrograma e informações como formato, bitrate, taxa de amostragem e BPM, quando disponíveis. Use **Configurações → Visualizador** para escolher o gráfico ou liberar mais espaço para a capa.
- **Aparência.** Escolha temas, use uma imagem como fundo com opacidade ajustável e ligue ou desligue a animação do fundo em **Configurações → Aparência**. O app tem layout horizontal e interface em português do Brasil, inglês, espanhol ou francês.
- **Discord Rich Presence.** Nas versões que incluem o SDK do Discord, pode mostrar no perfil a faixa em reprodução e detalhes de áudio.
- **Backup.** Em **Configurações → Backup**, exporte ou importe playlists, regras das playlists inteligentes, letras manuais e ajustes de sincronia. Guarde uma cópia dos arquivos de áudio separadamente.

## Descobrir músicas (Android)

Na barra inferior, abra **Descobrir** pela bússola. As buscas do Audius e do SoundCloud ficam em abas separadas. Use **Ouvir** para reproduzir as faixas disponíveis no player ou abra a publicação original. A disponibilidade de streaming varia por faixa.

No **Audius**, o filtro **Somente com download** mostra as faixas com download público entre os resultados carregados. Novos downloads são salvos em `Music/NickBar/Audius/` e aparecem na biblioteca e em **Baixadas**. As versões WAV criadas no **Estúdio** ficam em `Music/NickBar/Custom Music/` e aparecem em **Músicas**. A integração com o SoundCloud é para escuta online, com crédito a quem publicou a faixa.

## Letras sincronizadas (Android)

O NickBar dá prioridade à letra salva manualmente, depois à letra embutida no áudio e ao arquivo de letra ao lado da faixa. Você também pode guardar os arquivos em **Configurações → Biblioteca → Pasta de letras**. Use o mesmo nome base do áudio, como `Minha Música.flac` e `Minha Música.lrc`. O app aceita LRC, TTML, Lyricsfile e TXT.

Na tela de letras, use **Editar letra** para colar um texto ou importar um arquivo. A sincronia por linha ou por palavra depende das marcações do arquivo. O app mantém a tela acesa enquanto você acompanha a letra. Se as fontes locais estiverem vazias, a partir da **v0.1.8** o app pode buscar a letra no [LRCLIB](https://lrclib.net/). As letras obtidas pelo serviço podem ficar no cache para uso offline e recebem o crédito **Letra fornecida por LRCLIB**.

O NickBar tem [autorização do LRCLIB para integrar a API](https://lrclib.net/developers/authorizations/BHdlGWuV4ql8EGqyBbvs6FLAB9Ar-m-jyTqfqosgSak). Os direitos sobre as letras seguem as permissões de cada conteúdo. O crédito e o documento público também estão em **Configurações → Sobre o NickBar**.

## Segurança e transparência

O NickBar é um projeto de código aberto que disponibiliza seu código-fonte para inspeção e verificação independente.

Como parte do compromisso com a segurança dos usuários, as distribuições para Windows são submetidas a análises pelo VirusTotal.

Os relatórios individuais podem ser consultados nas notas de cada lançamento.

- [Lançamentos e relatórios de segurança](https://github.com/nickbar-dev/NickBar/releases)
- [Código-fonte](https://github.com/nickbar-dev/NickBar)
- [Reportar problemas de segurança](https://github.com/nickbar-dev/NickBar/security)

> [!TIP]
> Baixe o NickBar exclusivamente por meio do site oficial ou do repositório oficial no GitHub.

## Estrutura do repositório

| Diretório | Conteúdo |
| --- | --- |
| `app/` | Aplicativo Android e recursos compartilhados |
| `desktop/` | Aplicativo Desktop, em Kotlin/Java com Compose Multiplatform |
| `NickBar-Instalador/` | Script Inno Setup e identidade visual do instalador Windows |
| `cloudflare/` | Serviços e integrações online |
| `lyrics-catalog/` | Catálogo de letras |

## Compilar o projeto

### Android

Abra o projeto no **Android Studio** com **JDK 17** e **Android SDK 35**, sincronize o Gradle e execute a variante `debug`. Você também pode compilar pelo terminal.

```powershell
.\gradlew.bat :app:assembleDebug
```

No Linux ou macOS, use `./gradlew`. O APK de teste fica em `app/build/outputs/apk/debug/`.

- **Rich Presence.** Para compilar com esse recurso, instale o Android NDK e o CMake pelo SDK Manager e obtenha o SDK pelo portal de desenvolvedores do Discord. A compilação atual usa o AAR em `app/libs/discord_partner_sdk.aar` e os arquivos nativos em `app/src/main/cpp/discord-sdk/`.
- **Ranking.** Para ligar uma compilação ao ambiente do ranking, configure `nickbarRankingUrl`, `nickbarRankingAuthUrl` e `nickbarRankingAuthKey` com a URL pública do Worker, a URL do Supabase e a chave publicável do Supabase. Guarde os segredos administrativos no servidor.
- **SoundCloud.** Para habilitar a fonte em **Descobrir**, publique o Worker de `cloudflare/soundcloud/` e configure `SOUNDCLOUD_CLIENT_ID` e `SOUNDCLOUD_CLIENT_SECRET` como secrets do Worker. Use a origem HTTPS pública em `nickbarSoundCloudUrl` ao compilar o app.
- **Letras e atualizações.** Para desativar a busca online de letras ou o atualizador, use `-PnickbarUseExternalLyrics=false` ou `-PnickbarGithubUpdates=false`, respectivamente.

Para distribuir uma atualização, aumente o `versionCode`, crie a tag `vX.Y.Z` com o mesmo número do `versionName` e mantenha a assinatura da versão anterior. Anexe o APK assinado e as notas de lançamento à release.

### Desktop (Windows x64)

Na raiz do repositório, use JDK 21 e execute:

```powershell
.\gradlew.bat -p desktop run
```

Para gerar a distribuição com o runtime e as bibliotecas necessários:

```powershell
.\gradlew.bat -p desktop createDistributable
```

A distribuição fica em `desktop/build/compose/binaries/main/app/NickBar/`. Para compilar o instalador, abra `NickBar-Instalador/NickBar.iss` no Inno Setup 6.6 ou superior, depois de gerar a distribuição.

O Desktop utiliza partes do projeto Android durante a compilação. Mantenha o repositório inteiro, incluindo `app/`, ao compilar.

### Publicação de versões

- Android: tags `vX.Y.Z`, com APK assinado e numeração própria.
- Desktop: tags `desktop-vX.Y.Z`, com instalador EXE e distribuição ZIP para Windows x64.
- A etiqueta **Latest** deve continuar na release Android enquanto o atualizador mobile e os links existentes dependerem de `/releases/latest`.
- Mantenha os arquivos de distribuição nos anexos das releases, não na árvore do código-fonte.

## Créditos e integrações

- **PHY:** colaboração no Estúdio de efeitos.
- **LRCLIB:** fornecimento de letras quando encontradas pelo serviço.
- **Discord:** integração Rich Presence e autenticação opcional para o ranking.
- **Audius e SoundCloud:** integração com o catálogo de descoberta, conforme disponibilidade e suporte de cada plataforma.

## Comunidade, suporte e privacidade

Entre no [Discord do NickBar](https://discord.gg/uarXEFwGvX) para tirar dúvidas, trocar ideias e sugerir melhorias.

Para registrar um erro, abra uma [Issue no GitHub](https://github.com/nickbar-dev/NickBar/issues) com os passos para reproduzir o problema e o que aconteceu. Informe a plataforma, a versão do NickBar, a versão do sistema operacional e os passos para reproduzir o problema. No Android, use **Configurações → Sobre o NickBar → Copiar informações do app** para copiar os dados da versão. Se incluir capturas ou logs, oculte dados pessoais antes de publicar.

[Política de privacidade](https://nickbar-dev.github.io/privacidade.html) · [Termos de uso](https://nickbar-dev.github.io/termos.html)
