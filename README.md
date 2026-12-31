# Cofre Explorer (Android — Kotlin + Jetpack Compose)

Gerenciador de arquivos Android com **Cofre Criptografado (AES-256-GCM)** e acesso rápido por **Biometria ou PIN/Senha**, projetado para ocultar pastas inteiras de forma que desapareçam completamente do **Google Fotos**, da **Galeria** e de outros exploradores de arquivos.

## Novidades da versão 1.3.0

- **Copiar, Recortar / Mover e Colar em qualquer lugar**:
  - Transfira arquivos e pastas inteiras entre pastas no **Explorador**, entre pastas dentro do **Cofre** (movimentação instantânea no manifesto criptografado e cópia clonando os blocos criptografados sem expor conteúdo) e **entre Explorador e Cofre** com a barra flutuante **"Colar"**.
  - Proteção automática contra ciclos (mover/copiar pasta para dentro de si mesma) e renomeação automática em conflitos de nome.
- **Compartilhamento nativo (fora e dentro do Cofre)**:
  - Compartilhe 1 ou vários arquivos selecionados (via menu `⋮`, barra de seleção múltipla ou direto no visualizador interno).
  - No Cofre, os arquivos são preparados em área efêmera privada (`.nomedia`), mantendo o Cofre desbloqueado durante o compartilhamento e apagando/revogando tudo automaticamente ao trancar.
- **Seleção múltipla também no Cofre**:
  - Segure qualquer item/pasta no Cofre para selecionar vários e copiar, recortar, compartilhar, desocultar ou excluir de uma vez.

## Novidades da versão 1.2.1

- **Vídeo realmente em tela cheia ao girar o aparelho**:
  - Ao girar para paisagem, o vídeo ocupa toda a tela (edge-to-edge com suporte a cutout/notch), ocultando automaticamente a barra de status/navegação do Android e o título do arquivo.
  - Botões dedicados para **Ajustar / Preencher tela** (`FIT` / `ZOOM`) e **Girar / Tela cheia**, além de manter a tela acesa durante a reprodução.
- **Botões centrais de Anterior / Play-Pause / Próximo funcionando**:
  - Controles unificados em Jetpack Compose acima da camada de gestos (sem setas duplicadas nos cantos em vídeos e áudios), pulando automaticamente APKs e documentos ao avançar/voltar.
- **Arrastar na tela corre direto na barra de progresso (sem popup central)**:
  - Arrastar horizontalmente no vídeo ou dar toque duplo (`±10s`) movimenta a própria barra inferior em tempo real com tempo atual e delta discreto inline (ex.: `01:23 (+00:15)`), mantendo o vídeo livre.

## Novidades da versão 1.2.0

- **Miniaturas reais no Explorador e no Cofre**:
  - **Cofre**: miniaturas de fotos e vídeos geradas 100% em memória a partir dos arquivos criptografados (AES-256-GCM), com cache LRU apagado automaticamente ao trancar o Cofre (zero cópias em disco).
  - **Explorador**: miniaturas de fotos (com correção EXIF), vídeos, primeira página de PDFs e ícone real de APKs.
  - Botão **Grade / Lista** em ambas as abas para ver miniaturas maiores em 3 colunas.
- **Player de vídeo com gesto de arrastar o dedo na tela**:
  - Arraste o dedo para a direita/esquerda sobre o vídeo para avançar ou voltar com prévia em tempo real (HUD com delta `+00:15` / `-00:08`, tempo exato e barra de progresso) + toque duplo nas laterais para pular ±10s.
- **Filtros de ordenação (Nome, Data de criação e Tamanho)**:
  - Chips diretos de ordenação no Explorador e no Cofre com inversão crescente/decrescente em 1 toque.

## Novidades da versão 1.1.0

- **Tudo funciona direto com o Cofre aberto (sem precisar restaurar)**:
  - **Vídeos e áudios**: player interno atualizado para **Media3 ExoPlayer** (`TextureView` compatível com `FLAG_SECURE`), com streaming direto dos blocos AES-256-GCM em RAM e botão **"Abrir com outro player"** (VLC, MX Player, etc.).
  - **Fotos**: carregamento seguro contra falta de memória (`inSampleSize` até 2048px) com correção automática de rotação **EXIF**, zoom por pinça e opção **"Abrir com outro app"**.
  - **Instalação direta de APKs**: 1 toque em qualquer `.apk` (no Cofre ou no Explorador) abre o instalador nativo do Android, pedindo automaticamente a permissão **"Instalar apps desconhecidos"** e retomando a instalação logo em seguida.
  - **Documentos e demais arquivos (PDF, DOCX, XLSX, PPTX, ZIP, RAR, EPUB, etc.)**: 1 toque abre diretamente no aplicativo instalado no aparelho sem desocultar o arquivo para o armazenamento público.
- **Área efêmera privada + auto-lock inteligente**:
  - Arquivos abertos em apps externos ou APKs são preparados em `cacheDir/vault_open_session/` (com `.nomedia`, invisível para o Google Fotos e outros exploradores), servidos via `FileProvider` com permissão temporária e **apagados/revogados imediatamente** ao trancar o Cofre ou reiniciar o app.
  - O Cofre permanece aberto enquanto você visualiza o arquivo ou instala um APK (timeout de segurança de 10 minutos para ausências longas).

## Recursos principais

- **Explorador de Arquivos completo**: navegação na memória interna, atalhos rápidos (Câmera, DCIM, Imagens, Downloads, Vídeos, Documentos, WhatsApp), busca, ordenação, criação/renomeação/exclusão de pastas, seleção múltipla e instalação direta de APKs.
- **Ocultação real de pastas (Cofre AES-256-GCM)**:
  - Cada arquivo é criptografado em blocos de 64 KiB com chave única de 256 bits protegida pela chave mestra no **Android Keystore** (*envelope encryption*).
  - Os nomes de arquivos e a árvore de pastas ficam apenas em um manifesto criptografado (`manifest.cfv`) dentro do armazenamento interno privado do app (`filesDir/cofre_vault`), protegido ainda com `.nomedia`.
  - Após gravar e validar a criptografia, os originais são removidos do armazenamento compartilhado e excluídos imediatamente do **MediaStore** (evitando miniaturas fantasmas no Google Fotos e na Galeria).
- **Fácil acesso com Biometria ou PIN/Senha**:
  - Botão direto **Cofre** na barra superior, na barra inferior e no cartão da tela inicial.
  - Desbloqueio imediato por impressão digital/rosto (`BiometricPrompt`) ou PIN/senha (hash `PBKDF2WithHmacSHA256` com 120.000 iterações e bloqueio temporário após 5 tentativas incorretas).
- **Segurança adicional**:
  - `FLAG_SECURE` bloqueia prints, gravação de tela e prévia na tela de apps recentes enquanto o Cofre estiver aberto.
  - Backup em nuvem do Android desativado.
  - Trava automática ao minimizar o app ou apagar a tela (com janela inteligente para abertura externa de arquivos e APKs).

## Como compilar / instalar

```bash
# Executar testes unitários e gerar o APK de debug
gradle testDebugUnitTest assembleDebug
```

O APK gerado fica em:
`app/build/outputs/apk/debug/app-debug.apk`

Ou abra a pasta `CofreExplorer` diretamente no **Android Studio**.
