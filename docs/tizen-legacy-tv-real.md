# Tizen Legacy em TV real (Samsung 2017)

Relato de instalação e uso do JOTV numa Samsung de 2017, com os tropeços reais
do caminho e como sair deles. O README dizia que o modo Legacy tinha sido
conferido no Chromium 47 em computador, mas ainda não numa TV de 2017. Este
documento registra esse teste em hardware real.

## Ambiente testado

| Item | Valor |
|---|---|
| TV | Samsung UN50MU6100 (2017), 50", 3840×2160 |
| Sistema da TV | Tizen 3.0, firmware 1410 (o mais recente para o modelo) |
| Modo do JOTV | Tizen Legacy (sem Plugins e sem P2P) |
| Arquivo instalado | `JOTV-Tizen-v1.3.39.wgt` (release v1.0.37) |
| Computador | Windows, Tizen Studio 6.1, TV e PC na mesma rede cabeada |
| Espaço livre na TV | Pouco: na casa dos 20–40 MB, mesmo removendo apps |

## Resultado

- A instalação direta funcionou **sem reassinar** o `.wgt` nesta TV:
  `tizen install -n JOTV-Tizen-v1.3.39.wgt -t <nome-da-tv>` concluiu com
  `install completed` em poucos segundos.
- O app abriu na TV no modo Legacy e chegou à tela inicial.
- Addons HTTP em português (fontes de vídeo sem P2P) puderam ser instalados
  pela lista de addons do próprio app.
- Addons que dependem de torrent/P2P **não** funcionam neste modo, como o
  README já avisa. Quem procura fontes dubladas numa TV de 2017–2019 precisa
  de addon HTTP; o caminho torrent só existe no modo completo (2020+) ou com
  um serviço de debrid resolvendo o link antes.
- Ainda **não** foi confirmado neste teste: reprodução completa de um filme
  até o fim, qualidade máxima alcançada e comportamento em uso longo. Este
  relato cobre instalação, abertura e instalação de addons.

## O erro que mais trava: `sdb connect` falha com a TV respondendo ao ping

Sintoma: o `ping <ip-da-tv>` responde normalmente, mas
`sdb connect <ip-da-tv>:26101` retorna `failed to connect` sem parar, mesmo
depois de reiniciar a TV e o servidor do `sdb`.

Causa encontrada: a TV só aceita a conexão de desenvolvimento vinda do
**Host PC IP** cadastrado na tela do modo desenvolvedor. Se o IP do
computador mudar (o roteador entrega outro endereço, por exemplo), a TV
recusa a conexão em silêncio — e a tela do modo desenvolvedor pode nem
mostrar o IP antigo, parecendo que o campo está vazio, mesmo com o cadastro
salvo.

Correção, nesta ordem:

1. No computador, descubra o IP atual (`ipconfig` no Windows).
2. Na TV, abra Apps, digite **1 2 3 4 5** num controle **com números** (o
   controle novo, sem números, não abre essa tela) e confira o Host PC IP.
3. Se estiver diferente do IP atual do computador, corrija, confirme e
   reinicie a TV (segurar o power por uns 5 segundos até ela apagar e
   acender sozinha; se não funcionar, tirar da tomada por 1 minuto).
4. Conecte de novo:

   ```sh
   sdb connect <ip-da-tv>:26101
   sdb devices
   ```

   O `sdb devices` precisa listar a TV antes de tentar instalar.

Dica para não repetir o problema: reserve um IP fixo para o computador no
roteador, ou confira o IP do PC antes de cada atualização do app.

## Outros tropeços reais

### `'sdb' não é reconhecido` no Windows

O Tizen Studio não coloca o `sdb` e o `tizen` no PATH do Windows. Num CMD
novo, rode antes (ajuste a pasta se instalou em outro lugar):

```bat
cd %USERPROFILE%\Downloads
set PATH=C:\tizen-studio\tools;C:\tizen-studio\tools\ide\bin;%PATH%
```

Isso vale só para aquela janela do CMD. Fechou, precisa repetir. Rode um
comando por vez e espere a resposta de cada um.

### Pouco espaço livre na TV

TVs dessa geração têm armazenamento interno pequeno e os apps básicos da
Samsung **não podem ser excluídos** — nem pela TV, nem pelo modo
desenvolvedor, que só instala. Dá para remover apps baixados e limpar o
cache em Apps → engrenagem. O `.wgt` do JOTV tem poucos MB e cabe mesmo com
pouco espaço, mas vale conferir o espaço livre antes de instalar.

### Certificado

Nesta TV o arquivo da release instalou como veio. Se aparecer
`Check certificate error`, siga o caminho completo do README (certificado
Samsung com o DUID da própria TV e reassinar). Lembrete do README que vale
repetir: trocar de certificado depois obriga desinstalar o app antes, e isso
apaga os dados do JOTV na TV — faça backup em Configurações antes.

### Atualizar

Baixe o `.wgt` novo e instale por cima, sem desinstalar, repetindo só a
conexão e o `tizen install`. Antes, confira se o IP do computador continua o
mesmo cadastrado na TV (ver o erro do `sdb connect` acima).

## Checklist rápido (2017–2019)

1. TV e computador na mesma rede; anote o IP atual do computador.
2. Apps → **1 2 3 4 5** (controle com números) → modo desenvolvedor ligado
   com o IP do computador → reiniciar a TV.
3. CMD com o PATH do Tizen Studio (Windows) e na pasta do `.wgt`.
4. `sdb connect <ip-da-tv>:26101` e `sdb devices` listando a TV.
5. `tizen install -n JOTV-Tizen-v<versão>.wgt -t <nome-da-tv>`.
6. Abrir o JOTV em Apps. Em 2017–2019 ele entra no Legacy: sem Plugins e
   sem P2P, então escolha addons HTTP.
7. Se o `sdb connect` falhar com ping respondendo, volte ao Host PC IP —
   é o IP do computador que mudou.

## Atualização v1.3.40 (2026-12-24)

A v1.3.40 foi instalada por cima da anterior na mesma UN50MU6100 (2017),
sem desinstalar, pelo mesmo caminho: conferir IP do PC, `sdb connect` e
`tizen install -n JOTV-Tizen-v1.3.40.wgt -t <nome-da-tv>`. Instalação
confirmada na TV real.

## Sugestão: aviso de atualização dentro do app

Hoje quem usa Tizen só descobre versão nova abrindo o GitHub no PC. Um
aviso dentro do app ajudaria muito: consultar as releases, comparar com a
versão instalada e mostrar popup com as novidades e QR/link do `.wgt`.

Limite honesto: app instalado pelo modo desenvolvedor não se autoinstala
`.wgt` sozinho na Samsung; a instalação continua pelo PC. O aviso não
resolve isso, mas o usuário descobre a atualização na TV, como acontece em
outros apps (ex.: Revera).
