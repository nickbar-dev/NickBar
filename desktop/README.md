# NickBar Desktop

Reprodutor de músicas locais para Windows, desenvolvido em Kotlin e Java com Compose Multiplatform. A primeira release pública é a v0.1.0, publicada em 19 de dezembro de 2026.

[Release Desktop v0.1.0](https://github.com/nickbar-dev/NickBar/releases/tag/desktop-v0.1.0) · [Site oficial](https://nickbar-dev.github.io/) · [README principal](../README.md)

## Instalação

A distribuição oficial destina-se ao Windows 10 e 11, x64. Há duas opções:

- Instalador EXE: instalação para o usuário atual, com idioma selecionável e atalho opcional.
- ZIP portátil: extraia todos os arquivos e abra `NickBar.exe`.

Ambas incluem o ambiente Java. O runtime, as bibliotecas e o executável precisam permanecer na mesma estrutura de diretórios. Os dados locais da versão Desktop são compartilhados entre essas duas distribuições no mesmo usuário do Windows, em `%LOCALAPPDATA%/NickBar/desktop` (além das preferências do aplicativo).

## Recursos

- Biblioteca local com pesquisa, ordenação, artistas, álbuns, gêneros, capas e playlists.
- Player imersivo com modos de capa, letras, visualizador, espectrograma e Estúdio.
- Letras sincronizadas por linha ou palavra conforme as marcações disponíveis, busca LRCLIB e edição manual.
- Equalização, velocidade, tonalidade, efeitos em tempo real e exportação em WAV.
- Mixagem de playlists com formas de onda, BPM estimado, grade de batidas, entrada/saída e prévia.
- Editor de etiquetas e capas em formatos compatíveis.
- Rich Presence e conta opcional do Discord, rankings locais e online.
- Temas, cores da capa e idiomas português, inglês, espanhol e francês.

O Estúdio de efeitos foi desenvolvido em colaboração com PHY.

## Desenvolvimento

### Requisitos

- Windows x64 para compilar e empacotar a distribuição oficial.
- JDK/JBR 21 e acesso à internet na primeira compilação.
- Inno Setup 6.6 ou superior somente se for gerar o instalador personalizado.

Clone o repositório completo. O build Desktop reutiliza arquivos compartilhados do diretório `app/`, sem depender de um emulador Android.

A partir da raiz do projeto, execute no PowerShell:

```powershell
.\gradlew.bat -p desktop run
```

O Gradle Wrapper resolve as dependências do Compose, FFmpeg/JavaCPP e bibliotecas auxiliares. O Android continua em seu build independente.

### Distribuição

```powershell
.\gradlew.bat -p desktop createDistributable
```

Resultado: `desktop/build/compose/binaries/main/app/NickBar/`.

Para gerar um ZIP portátil com a pasta completa (exemplo da v0.1.0):

```powershell
Compress-Archive -Path ".\desktop\build\compose\binaries\main\app\NickBar" -DestinationPath ".\NickBar-Desktop-0.1.0-Windows-x64-Portable.zip" -Force
```

Para o instalador, abra `NickBar-Instalador/NickBar.iss` no Inno Setup Compiler e compile com Ctrl+F9. O EXE será criado em `NickBar-Instalador/output/`.

Antes de cada release, teste as duas distribuições, atualize as versões do build e do instalador, preserve o AppId do Inno Setup e publique os arquivos na release com tag `desktop-vX.Y.Z`. Mantenha a etiqueta Latest na release Android até que os mecanismos de atualização estejam separados por plataforma.

## Observações técnicas

- A análise de BPM e o alinhamento de batidas são estimativas; ajuste manualmente quando necessário.
- A reprodução utiliza o motor de áudio Desktop, e não há promessa de saída bit-perfect ou mixagem sem interrupções em todos os formatos.
- A disponibilidade de capas externas, letras e integrações online depende dos serviços e da conexão.
- Recursos e comportamentos podem diferir da versão Android. Não há distribuição oficial para outras arquiteturas ou sistemas operacionais nesta release.
- Na v0.1.0, consulte a release Desktop diretamente para verificar atualizações: o botão de verificação genérico ainda aponta para a release principal do repositório.

## Suporte

Abra uma [issue](https://github.com/nickbar-dev/NickBar/issues) incluindo a versão do sistema, versão do aplicativo, passos e informações relevantes. Oculte dados pessoais, credenciais e caminhos privados dos logs antes de publicar.
