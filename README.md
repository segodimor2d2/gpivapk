# GROUPED IMAGEM AND VIDEO ANDROID (gpiv)

Player de vídeo Android baseado em **Kotlin + Jetpack Compose + libmpv + FFmpeg**.

O projeto utiliza o `mpv-android` como fonte das bibliotecas nativas e precisa que as dependências nativas sejam preparadas antes da compilação do `gpivapk`.

## Seleção de miniaturas e renomeação

Ao carregar uma pasta, os arquivos são ordenados pelo timestamp `yyyyMMddHHmmss` do nome em ordem decrescente. Sem timestamp válido, a data de modificação é usada em ordem decrescente na mesma lista. Dentro do mesmo timestamp, a sequência é crescente; os demais empates são resolvidos pelo nome. Toque em `#` e confirme em **Continuar** para abrir o popup preto com as miniaturas das imagens e vídeos da pasta atual. Clique nas miniaturas na ordem desejada: cada seleção recebe um número no canto. Clicar novamente remove a seleção e ajusta a numeração. Os botões **Aplicar AHP** e **Renomear na ordem** são habilitados quando a geração termina e há pelo menos um selecionado. O primeiro compara apenas os selecionados, reutilizando as miniaturas; o segundo renomeia diretamente na ordem dos cliques. Arquivos não selecionados permanecem intactos. Outros tipos de arquivo são ignorados, sem exclusão. A identificação usa o conteúdo, inclusive para arquivos sem extensão.

Os thumbnails ficam lado a lado: A à esquerda e B à direita. O slider horizontal começa em `=`: esquerda favorece A, direita favorece B. A intensidade vai de 2 a 9 em cada direção; o centro equivale a 1. Toque ou arraste e solte para salvar e avançar. Todos os pares são avaliados (`n × (n − 1) / 2` comparações). Para retomar uma avaliação após fechar o popup, selecione os mesmos arquivos na mesma ordem e clique em **Aplicar AHP**.

Ao completar a última comparação, o autovetor principal da matriz recíproca determina a ordem, do mais preferido ao menos preferido. Empates mantêm a ordem de seleção. O resultado mostra a razão de consistência CR para até 15 arquivos; acima disso, mostra o índice CI. CR acima de 10% é indicado no resultado, sem bloquear a renomeação.

Os nomes ficam sem extensão: `.<pasta><Im ou Mv><yyyyMMddHHmmss>_<sequência>`. A data e hora local são as do início da renomeação; a sequência começa em 1010 e aumenta de 4 em 4. Exemplo: `.FériasIm20261013153045_1010`.

A operação verifica colisões e usa nomes temporários com um registro interno de recuperação. Se houver falha, tenta restaurar os nomes originais e conserva as avaliações para nova tentativa. Depois de uma interrupção, abrir o popup tenta recuperar uma renomeação pendente. Ao concluir, a pasta atual é recarregada para aplicar a ordenação por timestamp e abrir o primeiro arquivo da lista reordenada. A pasta `gpvlogs/thumbnails` é removida somente após a renomeação completa; falhas na limpeza aparecem no resultado.

## Corte por frame com [CUT]

O botão **CT** mantém o fluxo anterior: copia os pacotes de vídeo e áudio sem
recodificar. É mais rápido, preserva o codec e começa no keyframe disponível
anterior ao marcador A, podendo incluir frames anteriores ao ponto marcado.
Os dois botões usam os marcadores A/B e exportam para a pasta aberta; cada um
mostra seu próprio resultado e apenas um corte pode executar por vez.

Marque A e B nos frames desejados e pressione **[CUT]**. O corte usa os tempos de
apresentação dos marcadores e os frames decodificados, incluindo os frames A e B.
Não depende de o marcador A ser um keyframe nem calcula o corte pelo FPS médio.
Marcadores invertidos são ordenados pelo tempo; A e B iguais exportam um frame.

O vídeo é recodificado em **MOV/MJPEG**, com qualidade fixa alta, pois a compilação
atual do FFmpeg inclui esse encoder. O resultado pode ser maior e o processamento
mais demorado do que a antiga cópia de pacotes. A saída usa extensão `.mov`.
O áudio é copiado com a mesma origem de tempo do vídeo para preservar a
sincronização; seus limites têm a precisão dos pacotes do codec de áudio.

Teste de integração da rotina nativa em Linux, com FFmpeg e suas bibliotecas de
desenvolvimento instalados:

```bash
python3 app/src/test/native/test_frame_accurate_cut.py
```

O teste verifica o conteúdo dos frames inicial/final, timestamps e contagem,
incluindo B-frames, taxa variável, início/fim do vídeo, frame único, áudio e
timestamps com origem diferente de zero.

## Abrir pasta por intent

Envie a ação `com.rec.gpiv.action.OPEN_FOLDER` com a URI da pasta em `Intent.data`.
O GPIV carrega os arquivos da pasta e abre o primeiro na ordenação habitual.
Exemplo via ADB (o aplicativo precisa ter acesso ao armazenamento):

```bash
adb shell am start -a com.rec.gpiv.action.OPEN_FOLDER -d 'file:///storage/emulated/0/Movies' -p com.rec.gpiv
```

De outro aplicativo, use uma URI de árvore SAF obtida com `ACTION_OPEN_DOCUMENT_TREE`:

```kotlin
val intent = Intent("com.rec.gpiv.action.OPEN_FOLDER").apply {
    setPackage("com.rec.gpiv")
    data = folderUri
    clipData = ClipData.newRawUri("Pasta", folderUri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
startActivity(intent)
```

Se o aplicativo remetente tiver as permissões correspondentes, também pode enviar
`FLAG_GRANT_WRITE_URI_PERMISSION` e `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`.
A ausência de permissão persistente não impede o uso da concessão temporária.
URIs `file://` exigem acesso direto à pasta; entre aplicativos Android, prefira SAF.
`ACTION_VIEW` também reconhece pastas locais, árvores SAF e os tipos
`vnd.android.document/directory`, `resource/folder` e `inode/directory`.
Uma URI de documento de pasta do provedor de armazenamento externo pode ser
aberta quando o GPIV tem acesso direto ao caminho local; para outros provedores,
envie a URI de árvore SAF.

## 1. Requisitos

Sistema Linux, recomendado Arch Linux.

Ferramentas básicas:

```bash
git
curl
wget
unzip
tar
pkg-config
make
cmake
```

Java:

```text
JDK 17
```

Android:

```text
Android SDK
Android NDK 28.2.13676358
Android NDK 29.0.14206865
Android SDK Platform 36
Android SDK Build-Tools 36.0.0
Android Command-line Tools
```

O `gpivapk` utiliza o NDK:

```text
28.2.13676358
```

O `mpv-android` utiliza o NDK:

```text
29.0.14206865
```

São necessários os dois.

---

# 2. Diretórios utilizados

Neste exemplo:

```text
/home/usuario/
├── Android/
│   └── Sdk/
│
└── 03android/
    ├── gpivapk/
    └── mpv-android/
```

O `gpivapk` espera encontrar o `mpv-android` como projeto irmão:

```text
03android/
├── gpivapk/
└── mpv-android/
```

---

# 3. Android SDK

Defina:

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
```

Para deixar permanente no `zsh`:

```bash
echo 'export ANDROID_HOME="$HOME/Android/Sdk"' >> ~/.zshrc
echo 'export ANDROID_SDK_ROOT="$ANDROID_HOME"' >> ~/.zshrc
source ~/.zshrc
```

Confira:

```bash
echo "$ANDROID_HOME"
```

Deve retornar algo como:

```text
/home/usuario/Android/Sdk
```

---

# 4. Android Command-line Tools

Instale o Android Command-line Tools no SDK:

```text
$ANDROID_HOME/cmdline-tools/latest/
```

O executável deverá existir em:

```bash
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager
```

Teste:

```bash
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --version
```

---

# 5. Instalar componentes do Android SDK

Aceite as licenças:

```bash
yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses
```

Instale os componentes necessários:

```bash
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager \
    "platform-tools" \
    "platforms;android-36" \
    "build-tools;36.0.0" \
    "ndk;28.2.13676358" \
    "ndk;29.0.14206865"
```

Confira:

```bash
ls -ld "$ANDROID_HOME/ndk/28.2.13676358"
ls -ld "$ANDROID_HOME/ndk/29.0.14206865"
```

---

# 6. Clonar o gpivapk

```bash
cd ~/03android

git clone https://github.com/segodimor2d2/gpivapk.git
cd gpivapk
```

Usar a branch de desenvolvimento:

```bash
git checkout develop
```

Confira:

```bash
git status
```

---

# 7. Clonar o mpv-android

O `gpivapk` utiliza um checkout específico do `mpv-android`.

Clone:

```bash
cd ~/03android

git clone https://github.com/mpv-android/mpv-android.git
cd mpv-android
```

O projeto deve usar o commit:

```text
474111adc4abe5b67f3f8082c8a307e80d45c174
```

Confira:

```bash
git checkout 474111adc4abe5b67f3f8082c8a307e80d45c174
```

Confirme:

```bash
git rev-parse HEAD
```

Resultado esperado:

```text
474111adc4abe5b67f3f8082c8a307e80d45c174
```

---

# 8. Preparar o NDK r29 para o mpv-android

O `buildall.sh` do `mpv-android` procura o NDK em:

```text
buildscripts/sdk/android-ndk-r29
```

O NDK instalado pelo Android SDK fica em:

```text
$ANDROID_HOME/ndk/29.0.14206865
```

Crie o link simbólico:

```bash
cd ~/03android/mpv-android

mkdir -p buildscripts/sdk

ln -s "$ANDROID_HOME/ndk/29.0.14206865" \
    buildscripts/sdk/android-ndk-r29
```

Confira:

```bash
ls -ld buildscripts/sdk/android-ndk-r29
```

Deve mostrar:

```text
android-ndk-r29 -> /home/usuario/Android/Sdk/ndk/29.0.14206865
```

Confira também o toolchain:

```bash
ls -ld buildscripts/sdk/android-ndk-r29/toolchains/llvm/prebuilt/*
```

Deve existir:

```text
linux-x86_64
```

---

# 9. Baixar as dependências do mpv-android

Entre no diretório `buildscripts`:

```bash
cd ~/03android/mpv-android/buildscripts
```

Execute:

```bash
./include/download-deps.sh
```

Esse script prepara as fontes utilizadas pelo build, incluindo:

```text
deps/mbedtls
deps/dav1d
deps/ffmpeg
deps/freetype2
deps/fribidi
deps/harfbuzz
deps/unibreak
deps/libxml2
deps/fontconfig
deps/libass
deps/lua
deps/libplacebo
deps/curl
deps/mpv
```

Confira pelo menos as dependências do FFmpeg:

```bash
ls -ld \
    deps/mbedtls \
    deps/dav1d \
    deps/ffmpeg \
    deps/libxml2
```

---

# 10. Compilar as dependências do mpv-android

O FFmpeg precisa ser compilado para `arm64`.

Execute:

```bash
cd ~/03android/mpv-android/buildscripts

./buildall.sh --arch arm64 --only-deps mpv
```

Esse comando prepara as dependências necessárias para o `mpv`.

O processo gera, entre outros arquivos:

```text
deps/ffmpeg/_build_arm64/libavutil/avconfig.h
```

Esse arquivo é importante porque o `gpivapk` inclui headers gerados pelo FFmpeg.

Confirme:

```bash
ls -l \
    ~/03android/mpv-android/buildscripts/deps/ffmpeg/_build_arm64/libavutil/avconfig.h
```

Se o arquivo existir, o FFmpeg arm64 foi preparado.

---

# 11. Verificar a estrutura final

A estrutura mínima deverá ser semelhante a:

```text
~/03android/
├── gpivapk/
└── mpv-android/
    └── buildscripts/
        ├── deps/
        │   ├── ffmpeg/
        │   │   └── _build_arm64/
        │   │       └── libavutil/
        │   │           └── avconfig.h
        │   ├── mbedtls/
        │   ├── dav1d/
        │   └── libxml2/
        │
        └── sdk/
            └── android-ndk-r29 -> $ANDROID_HOME/ndk/29.0.14206865
```

---

# 12. Compilar o gpivapk

Entre no projeto:

```bash
cd ~/03android/gpivapk
```

Compile:

```bash
./gradlew assembleDebug
```

Uma compilação correta termina com:

```text
BUILD SUCCESSFUL
```

---

# 13. Instalar no Android

Com um dispositivo Android conectado via ADB:

```bash
adb devices
```

Depois:

```bash
./gradlew installDebug
```

---

# 14. Build completo

O comando normal para testar o projeto é:

```bash
cd ~/03android/gpivapk
./gradlew assembleDebug
```

Para instalar:

```bash
./gradlew installDebug
```

---

# 15. Problema: `libavutil/avconfig.h: No such file or directory`

Erro:

```text
fatal error: 'libavutil/avconfig.h' file not found
```

Esse arquivo não pertence diretamente ao código-fonte original do FFmpeg.

Ele é gerado durante a configuração/compilação do FFmpeg.

Verifique:

```bash
ls -l \
    ~/03android/mpv-android/buildscripts/deps/ffmpeg/_build_arm64/libavutil/avconfig.h
```

Se não existir, volte para:

```bash
cd ~/03android/mpv-android/buildscripts
```

Execute:

```bash
./include/download-deps.sh
```

Depois:

```bash
./buildall.sh --arch arm64 --only-deps mpv
```

E verifique novamente o arquivo.

---

# 16. Problema: `Target mbedtls not found`

Erro:

```text
Target mbedtls not found
```

Isso significa que os fontes das dependências ainda não foram preparados.

Execute:

```bash
cd ~/03android/mpv-android/buildscripts
./include/download-deps.sh
```

Depois:

```bash
./buildall.sh --arch arm64 --only-deps mpv
```

---

# 17. Problema: `Can't find toolchain inside NDK`

Erro:

```text
Can't find toolchain inside NDK
```

Verifique:

```bash
ls -ld \
    ~/03android/mpv-android/buildscripts/sdk/android-ndk-r29/toolchains/llvm/prebuilt/*
```

Deve existir:

```text
linux-x86_64
```

Se o link do NDK não existir:

```bash
cd ~/03android/mpv-android

mkdir -p buildscripts/sdk

ln -s "$ANDROID_HOME/ndk/29.0.14206865" \
    buildscripts/sdk/android-ndk-r29
```

---

# 18. Limpeza

Evite apagar caches ou diretórios inteiros sem necessidade.

Para limpar somente o build do FFmpeg:

```bash
cd ~/03android/mpv-android/buildscripts
./buildall.sh --arch arm64 --only-deps mpv --clean
```

Use `--clean` somente quando realmente for necessário recompilar as dependências.

No `gpivapk`, para uma limpeza normal do Gradle:

```bash
cd ~/03android/gpivapk
./gradlew clean
```

Depois:

```bash
./gradlew assembleDebug
```

---

# 19. Verificação rápida de uma máquina nova

Depois de preparar tudo, estes comandos devem funcionar:

```bash
java -version
```

```bash
ls -ld "$ANDROID_HOME/ndk/28.2.13676358"
```

```bash
ls -ld "$ANDROID_HOME/ndk/29.0.14206865"
```

```bash
ls -ld ~/03android/mpv-android/buildscripts/sdk/android-ndk-r29
```

```bash
ls -l \
    ~/03android/mpv-android/buildscripts/deps/ffmpeg/_build_arm64/libavutil/avconfig.h
```

E finalmente:

```bash
cd ~/03android/gpivapk
./gradlew assembleDebug
```

O resultado esperado é:

```text
BUILD SUCCESSFUL
```

---

# 20. Resumo — instalação do zero

Em uma máquina nova, a sequência principal é:

```bash
# Diretórios
mkdir -p ~/03android
cd ~/03android

# gpivapk
git clone https://github.com/segodimor2d2/gpivapk.git
cd gpivapk
git checkout develop

# mpv-android
cd ~/03android
git clone https://github.com/mpv-android/mpv-android.git
cd mpv-android
git checkout 474111adc4abe5b67f3f8082c8a307e80d45c174

# Link do NDK r29
mkdir -p buildscripts/sdk
ln -s "$ANDROID_HOME/ndk/29.0.14206865" \
    buildscripts/sdk/android-ndk-r29

# Dependências
cd buildscripts
./include/download-deps.sh

# FFmpeg + dependências para arm64
./buildall.sh --arch arm64 --only-deps mpv

# Verificação
ls -l deps/ffmpeg/_build_arm64/libavutil/avconfig.h

# Build do aplicativo
cd ~/03android/gpivapk
./gradlew assembleDebug

# Instalação
./gradlew installDebug
```

## Observação importante

O `gpivapk` e o `mpv-android` são projetos separados.

O `gpivapk` **não deve depender de uma cópia pré-compilada do diretório `_build_arm64`** transferida de outra máquina.

O procedimento correto para uma máquina nova é:

```text
Android SDK
    ↓
NDK 28.2 + NDK 29
    ↓
mpv-android
    ↓
download-deps.sh
    ↓
buildall.sh --arch arm64 --only-deps mpv
    ↓
FFmpeg _build_arm64
    ↓
gpivapk
    ↓
./gradlew assembleDebug
```

Assim os artefatos nativos são gerados localmente na nova máquina.

### Exportação CRF no Android ARM64

O botão CRF comprime o vídeo inteiro com libx264, CRF ajustável e preset slow.
Os botões -com e +com ajustam o CRF de 16 a 51 em passos de 1. O valor inicial é 23.
O app salva a seleção para a próxima sessão. Quanto maior o CRF, maior a compressão.
A compressão roda em um serviço em primeiro plano e continua ao trocar de vídeo ou bloquear a tela.
Para cancelar, toque na porcentagem do player ou em Cancelar na notificação.
No Android 13 ou posterior, permita notificações para acompanhar o progresso fora do app.
O app processa um vídeo por vez e não retoma uma exportação após encerramento forçado.
A exportação usa o cache interno para uma cópia da entrada e outra da saída.
O app preserva o original e identifica as exportações pelo sufixo e pelo
comentário GPIV_CRF seguido do valor selecionado. HDR sinalizado como PQ, HLG ou Dolby Vision é recusado.
A exportação inclui o primeiro vídeo e as faixas de áudio, sem legendas.

Os executáveis libcrfffmpeg.so e libcrfffprobe.so são independentes das
bibliotecas de reprodução do mpv. O Android precisa extraí-los na instalação.
Para recompilar em Linux x86_64, configure GPIV_FFMPEG_ROOT em local.properties
e execute `bash scripts/build-crf.sh` na raiz com o NDK 28.2.13676358.
A versão usada do FFmpeg é c9e36046a338638279782cba4fba3299bf65f46b
(https://git.ffmpeg.org/ffmpeg.git). O script baixa e verifica o arquivo
do x264 do Debian. Os executáveis usam GPL v2 ou posterior. Ao redistribuir,
inclua a licença e disponibilize o código-fonte correspondente e o script.
