# Origem dos fundos e logos (tools/fundos.py)

- **Fonte:** LaunchBox Games Database — https://gamesdb.launchbox-app.com
  - Lista de jogos e imagens: arquivo público `https://gamesdb.launchbox-app.com/Metadata.zip`
    (Metadata.xml, Mame.xml). Não precisa de conta nem de chave de API.
  - Imagens: `https://images.launchbox-app.com/<FileName>` (o nome vem do Metadata.xml).
- **Tipos usados:** `Fanart - Background` (fundo); se o jogo não tiver, `Screenshot - Gameplay`;
  `Clear Logo` (logo). Prefere imagens sem região ou da América do Norte/mundo.
- **Termos:** a base é mantida pela comunidade do LaunchBox e as imagens são enviadas por usuários;
  os direitos das artes são dos donos dos jogos. Uso aqui: só exibição pessoal no console, sem
  redistribuir. O cache fica fora do git (`fundos-cache/`, no .gitignore).
- **Alternativa avaliada:** TheGamesDB (https://thegamesdb.net) tem fanart, clearlogo e screenshots,
  mas a API v1 exige chave pessoal; não foi usada.
- **No cartão:** `roms/<PASTA>/.fundos/<rom sem extensão>.jpg` (1024x600, JPEG 80%) e
  `roms/<PASTA>/.logos/<rom sem extensão>.png` (até 500x220).
