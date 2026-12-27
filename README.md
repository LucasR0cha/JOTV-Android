<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/logo-escuro.png">
  <img src="docs/readme/logo-claro.png" alt="Logo do JOTV" width="112">
</picture>

# JOTV

**Filmes, séries e TV ao vivo no celular, na televisão e no computador.**

Um app só para celular, tablet, Android TV, LG webOS, Samsung Tizen, Roku, Windows e Linux.<br>
O catálogo vem do TMDB, em português. Os vídeos vêm dos addons e dos plugins que você escolhe.

[![Baixar para Android](https://img.shields.io/badge/Android-baixar%20o%20APK-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39)
[![Baixar para LG webOS](https://img.shields.io/badge/LG%20webOS-baixar%20o%20IPK-A50034?style=for-the-badge&logo=lg&logoColor=white)](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39)
[![Baixar para Samsung Tizen](https://img.shields.io/badge/Samsung%20Tizen-baixar%20o%20WGT-1428A0?style=for-the-badge&logo=samsung&logoColor=white)](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39)
[![Baixar o JOTV Nativo para Samsung](https://img.shields.io/badge/Samsung%20nativo-baixar%20o%20TPK-1428A0?style=for-the-badge&logo=samsung&logoColor=white)](https://github.com/LucasR0cha/JOTV-Android/releases/tag/tizen-nativo-v0.1.1)
[![Baixar para Windows](https://img.shields.io/badge/Windows-baixar%20o%20instalador-0078D4?style=for-the-badge&logo=windows&logoColor=white)](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39)
[![Baixar para Linux](https://img.shields.io/badge/Linux-x64%20e%20ARM64-FCC624?style=for-the-badge&logo=linux&logoColor=black)](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.11)
[![Baixar para Roku](https://img.shields.io/badge/Roku-baixar%20o%20ZIP-6C3C97?style=for-the-badge&logo=roku&logoColor=white)](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.16)

[Novidades](#novidades) · [Galeria](#galeria) · [No Windows](#no-windows) · [No Linux](#no-linux) · [No Roku](#no-roku) · [Tudo o que o app faz](#tudo-o-que-o-app-faz) · [Versões compatíveis](#versões-compatíveis) · [Instalação](#instalação) · [Para desenvolvedores](#para-desenvolvedores)

</div>

<p align="center">
  <img src="docs/readme/vitrine.jpg" alt="JOTV na TV e no celular, com a Início em destaque" width="100%">
</p>

## O que é o JOTV

O JOTV junta num lugar só tudo o que você assiste. Capas, sinopses, elenco, trailers e notas vêm do
**TMDB**, sempre em português. Os vídeos vêm dos **addons no padrão Stremio** e dos **plugins** que você instala, e o
app escolhe sozinho a melhor fonte para o seu gosto (dublado ou legendado, até a qualidade que você
definir). Na TV tudo funciona pelo controle remoto, no celular pelo toque, e cada pessoa da casa tem o
próprio perfil com lista, histórico e progresso.

O JOTV não hospeda nem distribui vídeo nenhum. Leia o [aviso legal](#aviso-legal).

## Novidades

### JOTV 1.0.39

O histórico ficou mais confiável. O vídeo curto de aviso que o debrid manda no lugar do filme não marca mais o título como visto nem puxa o próximo episódio, o ponto salvo não se perde quando a fonte demora ou quando você desiste antes de tocar, e trocar de conta ou de perfil no meio da sincronia não mistura mais o histórico de duas pessoas.
Na LG, na Samsung e no Windows, legenda ASS e SSA de fora funciona, e a legenda escolhida à mão continua no mesmo idioma quando a fonte muda. Na LG e na Samsung, canal HLS de addon que pede um cabeçalho próprio toca, o som de outra fonte não chia mais quando a faixa muda o número de canais, e o torrent descobre quem manda pedaço estragado.
A lista de canais que volta vazia não apaga mais os canais que você já tinha. A loja e a tela Addons agora ficam só nos perfis de adulto.
A página do backup pelo Wi-Fi do Windows não serve mais para adivinhar o PIN, e a senha de um addon só vai para o servidor dele.
O Linux ainda está na 0.2.11, sem estas correções.
As novidades desta versão foram testadas em testes automáticos, ainda sem TV e celular físicos.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.11) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.16)

### Roku 1.0.16

O vídeo de aviso do debrid e o arquivo cortado no meio não contam mais como visto. O acesso ao WeTrakr e o link de addon ficam no perfil em que você estava, e a tela Addons sai do perfil infantil. Passou nos testes automáticos e no simulador. Ainda não foi vista num aparelho Roku físico.

[Baixar o Roku 1.0.16](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.16)

### JOTV Nativo para Samsung 0.1.1

As capas das coleções e o pôster personalizado agora aparecem em TV de até 2021, que não abre imagem WebP sozinha. A Início não abre mais apagada quando a TV está ocupada. Vieram também as correções da 1.0.39 que cabiam no app nativo, como a lista de canais que volta vazia e não apaga os que você já tinha, os especiais de série no debrid e a legenda ASS de plugin. Esta versão ainda não foi vista numa TV de verdade.

[Baixar o JOTV Nativo 0.1.1](https://github.com/LucasR0cha/JOTV-Android/releases/tag/tizen-nativo-v0.1.1)

### JOTV Nativo para Samsung 0.1.0

A Samsung ganhou um segundo app, escrito em C# e desenhado direto pela TV, sem o navegador por baixo. Ele faz o que o JOTV da Samsung já faz e ainda toca o som DTS, DTS-HD e TrueHD que a TV recusa, em estéreo. O JOTV de sempre (`.wgt`) continua sendo a versão principal e não muda. Os dois podem ficar na mesma TV, cada um com o seu ícone.
Numa TV Samsung de 2018 emulada, depois de andar pela Início, ele ficou entre 86 e 105 MB de memória e o `.wgt` entre 141 e 211 MB. A tela muda de 0,13 a 0,17 segundo depois da seta, contra 0,21 a 0,50. Reaberto poucos minutos depois, o `.wgt` ainda enche a tela primeiro, porque guarda as capas no disco da TV.
Serve para TVs de 2018 em diante (Tizen 4.0 ou mais novo). Por ser um app à parte ele começa vazio, e as notas da versão mostram como levar os seus dados.
Foi testado em emuladores de TV Samsung e ainda não foi visto numa TV de verdade. Se algo não funcionar, o `.wgt` continua valendo, e uma issue com o modelo e o ano da TV ajuda muito.

[Baixar o JOTV Nativo 0.1.0](https://github.com/LucasR0cha/JOTV-Android/releases/tag/tizen-nativo-v0.1.0)

### JOTV 1.0.38

O backup feito sem "Incluir chaves e sessões" não leva mais o link de addons, listas e serviços. Addon configurado, lista de canais, conta Xtream, guia, indexador da Usenet, repositório de plugins e capa de serviço de pôster podiam levar senha ou chave escondida dentro do endereço, e agora vão sem o link. No mesmo aparelho nada se perde, porque a restauração usa os links que já estão nele. Em outro aparelho o app mostra, antes e depois de restaurar, o que falta adicionar de novo.
Se você já mandou um backup sem chaves para alguém, apague o arquivo e troque as senhas e chaves dos addons, das listas e dos serviços que estavam nele. As versões antigas continuam levando os links até serem atualizadas.
As imagens e os vídeos das suas coleções continuam indo com o endereço inteiro. Se algum deles tiver chave, tire antes de compartilhar o arquivo.
A sincronia entre aparelhos que a Samsung recebeu na 1.3.40 chega a todas as versões. Deixar a TV pausada não desfaz mais o que você continuou vendo no celular, a pausa sobe na hora e no segundo certo, e série nova volta a chegar em Continuar assistindo pelo WeTrakr, pelo Simkl e pelo MDBList. No Android, o próximo episódio não entra mais já marcado como visto, nem abre no fim quando a primeira fonte dele falha.
Na Samsung, o controle agora chega aos cartões de Últimos trailers da Início.
O Linux ainda está na 0.2.11, sem estas correções.
As novidades desta versão foram testadas em testes automáticos, ainda sem TV e celular físicos.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.38) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.11) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.15)

### Roku 1.0.15

A sincronia da versão 1.0.38 chega ao Roku. A pausa grava o ponto na hora, sair de um vídeo que ficou parado não desfaz o que você viu depois em outro aparelho, e série nova começada em outro lugar entra no Continuar assistindo pelo WeTrakr.
O segundo exato do aparelho não é mais trocado pela porcentagem arredondada que o WeTrakr devolve, e fonte que para de responder não leva mais o ponto para o começo. Passou nos testes automáticos e no simulador. Ainda não foi vista num aparelho Roku físico.

[Baixar o Roku 1.0.15](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.15)

### Samsung Tizen 1.3.40

A Samsung ganhou a Usenet direto no provedor, que a LG, o Android e o computador já tinham. Em Configurações, Usenet (NNTP), você cadastra o provedor e um indexador Newznab, e os lançamentos entram na lista de fontes de cada título, sem debrid. Se a cópia de um indexador falhar no meio do filme, o app passa para a do outro no mesmo ponto. Lançamento em RAR compactado ou com senha ainda não toca.
A sincronia com outros aparelhos ficou mais fiel. Sair de um vídeo pausado na TV não desfaz mais o que você viu depois no celular, a pausa manda o ponto exato para o Stremio e a Nuvio, e série nova começada em outro aparelho chega ao Continuar assistindo também pelo WeTrakr, pelo Simkl e pelo MDBList.
O backup feito sem "Incluir chaves e sessões" não leva mais o link da última fonte, e o caminho da API e a prioridade de cada indexador agora vão junto.
A Usenet rodou no emulador oficial de TV Samsung (Tizen 10) com um provedor de teste. Ainda não foi vista numa TV Samsung de verdade nem com um provedor pago, e em TVs de 2017 e 2018 ela pode não ligar. Nesse caso o app avisa e o resto funciona igual.

[Baixar a Samsung 1.3.40](https://github.com/LucasR0cha/JOTV-Android/releases/tag/tizen-v1.3.40)

### Roku 1.0.14

O canal volta a abrir na TV. Da 1.0.3 à 1.0.13 ele fechava antes de mostrar a Início, porque a barra lateral lia um arquivo do aparelho num momento em que o Roku não deixa. Quem achou a causa numa Roku TV de verdade e publicou a correção foi o [Facund3s](https://github.com/Facund3s/JOTV-Roku), e esta versão parte do trabalho dele. Obrigado, Facund3s!
Em Addons, o Enviar pelo celular mostra um endereço e um PIN para mandar o link do addon do celular ou do computador da mesma rede, e a TV só instala depois do seu OK. O link pode ter até 8 mil letras.
Os textos seguem a altura de linha da TV, o contorno do foco acompanha a lista andando, o destaque de Continuar assistindo mostra nota, ano, gêneros e sinopse, e a barra de filtros das fontes pode mostrar tudo, só os tipos ou só os addons. Esta versão ainda não foi vista num aparelho Roku físico.

[Baixar o Roku 1.0.14](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.14)

### JOTV 1.0.37

Nas TVs LG e Samsung, quando a fonte falha no meio do vídeo e o player passa para outra, a nova continua do ponto em que você estava, sem voltar ao início. A importação de muitos addons de uma vez não para mais em "2 de 20" quando um addon não responde, porque cada um tem prazo próprio (LG, Samsung e computador).
Opções novas. Pular abertura e encerramento sozinho, em Configurações, Reprodução (Android, LG e Samsung, desligada por padrão). Fileiras visíveis na Início, com 1, 2 ou 3 fileiras de uma vez (LG e Samsung). Fonte própria na legenda por arquivo .ttf ou .otf (Android). No Android, a opção que mostra a lista de fontes na página do filme e da série ganhou esse nome e fica em Reprodução, no celular e na TV.
O Subir a qualidade sozinho (Melhoria de qualidade no Android) voltou a funcionar e agora vem desligado para todo mundo. Ligado, ele mede até 3 fontes de link direto com resolução maior e troca uma vez sem perder o ponto, sem abrir link com sinal de debrid.
O histórico ficou separado por perfil. Um perfil que trouxe da Nuvio só os addons não manda mais o que assiste para o perfil 1 da Nuvio, e ligar o Sincronizar histórico num perfil que divide o perfil da Nuvio com outro do aparelho é recusado com aviso. A busca de fontes ficou mais rápida e sem travas.
O Linux 0.2.11 traz a importação, o histórico e as fontes. O Roku 1.0.13 guarda o ponto na troca de fonte. As novidades desta versão foram testadas em testes automáticos, ainda sem TV e celular físicos.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.37) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.11) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.14)

### JOTV 1.0.36

No celular, a opção "Voltar no vídeo sem esperar" (Configurações, Reprodução) agora vem ligada. Ao voltar alguns minutos no filme, o trecho que já tocou sai do aparelho na hora, sem baixar de novo. O trecho fica guardado só enquanto o player está aberto, até 1 GB, e é apagado ao sair. Na Android TV ela continua desligada por padrão, porque pesa mais em TV box simples, e dá para ligar na mesma tela.
Na Android TV, a opção "Fontes só no player" passou a valer. A página do título esconde a lista de fontes e o Assistir abre o player direto, também nos episódios. A sinopse inteira chega ao Android. No celular, toque na sinopse da série para abrir e fechar o texto, e na TV a sinopse cortada recebe foco e o OK abre o texto inteiro num painel lateral.
No Ao vivo do Android, a opção Guia EPG, em Adicionar fonte, recebe o endereço de um guia XMLTV avulso. A programação aparece nos canais das outras fontes, o guia que já vem dos addons continua valendo e a mensagem diz quantos canais ganharam programação.
O backup entre aparelhos ficou mais completo, em todas as versões. O layout da Início (ordem, fileiras escondidas e nomes que você deu) e os favoritos de canais Xtream do Ao vivo passam nos dois sentidos entre celular, TVs e computador, inclusive em backups já salvos. Importar fonte de Ao vivo com código muito longo travava o computador e as TVs, e uma fileira com nome estranho no arquivo parava a importação no meio. Os dois foram corrigidos. O celular também leva agora a opção de mostrar a aba Addons no menu.
O Linux 0.2.10 traz as correções do backup. O Roku continua na 1.0.12. As novidades desta versão foram testadas em testes automáticos, ainda sem TV e celular físicos.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.36) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.10) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.12)

### JOTV 1.0.35

As fontes do Easynews pelo AIOStreams (Easynews, Easynews+ e Easynews++) tocam direto do servidor do Easynews, como link comum, em todas as versões. O usuário e a senha que vêm no link só vão para o próprio servidor do vídeo, e no Roku as legendas de outros servidores são baixadas à parte, sem a senha.
Fora do Roku, os catálogos e as listas do BingeCat voltaram a aparecer na Início, no painel Fileiras e na conta Nuvio, e a lista do som de outra fonte vem separada por addon e plugin, na ordem da sua configuração, sem as fontes que não servem como som. No Android, o Ajustar sozinho em remux tenta de novo decodificando os dois sons pelo próprio aparelho enquanto ouve, quando o aparelho decodifica o formato da faixa.
No Windows e no Linux, voltar alguns minutos no vídeo fica imediato, porque o player guarda o trecho que já tocou. No Android isso é a opção "Voltar no vídeo sem esperar" em Configurações, Reprodução, que vem desligada.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.35) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.9) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.12)

### JOTV 1.0.34

O Assistir pode seguir a ordem dos addons, em todas as versões. Em Configurações, Reprodução, "Assistir escolhe por" tem Melhor qualidade ou Ordem dos addons, e na tela de Addons o botão Tornar preferido leva o addon para o topo. Fora do Roku, o player abre na faixa do idioma escolhido em Idioma do áudio e ganhou Ajustes de som, com amplificação até 200 por cento, normalização, realce de diálogos, modo noturno e limitador.
Na legenda, o botão Ajustar sozinho compara a legenda externa com a que vem dentro do vídeo MKV e acerta o atraso e a velocidade com um toque. O ajuste à mão ganhou o passo de 0,1 s e o item Voltar ao tempo original, e fica salvo para aquela fonte e aquela legenda. A sincronia automática ao abrir o vídeo vem desligada nesta versão. Na Android TV, segurar OK num pôster da Início abre Ver detalhes, Esconder esta fileira e Organizar a Início. Na Samsung, a busca e a Início ficaram mais leves e entrou o Tamanho da interface.
O Linux 0.2.8 traz também o que saiu nas versões 1.0.31 a 1.0.33, com a Usenet de resultados juntos, a sincronia do som de outra fonte pela legenda e o endereço do provedor NNTP com `https://`.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.34) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.8) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.11)

### JOTV 1.0.33

No Android, o som de outra fonte ficou mais leve. Com vídeo em arquivo direto, o som do próprio vídeo fica desligado e o aparelho decodifica um áudio só, a imagem acompanha o som da outra fonte acelerando ou freando de leve em vez de cortar o som, e a outra fonte é aberta só para o som.
O endereço do provedor NNTP colado com `https://` passou a funcionar no Android, na LG e no Windows. Nas TVs LG e Samsung de 2020, o som de outra fonte em AC3, E-AC3, DTS, Opus, Vorbis ou FLAC passa a carregar pela versão do decodificador em JavaScript puro.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.33) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.7) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.9)

### JOTV 1.0.32

O ajuste sozinho do som de outra fonte passa a usar também a legenda embutida dos arquivos. Quando o vídeo e a outra fonte são MKV com legenda, o app compara o horário das falas dos dois e acerta o atraso do som sem precisar ouvir os dois áudios. Com a mesma legenda nos dois, o acerto sai quando o som entra, e o ajuste também responde em TV que não deixa o app ouvir o som do vídeo.
Só os horários das falas são lidos, por baixo. A legenda escolhida não muda e nada aparece na tela. Sem legenda nos dois arquivos, o ajuste segue pela comparação do som, como antes.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.32) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.7) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.9)

### JOTV 1.0.31

A Usenet junta os resultados iguais. A mesma versão encontrada em vários indexadores vira um resultado só, cada indexador ganhou uma prioridade de 1 a 5 e, quando a cópia de um não baixa ou perdeu artigos, o app passa para a do outro, inclusive no meio do vídeo. Pacote de temporada abre o episódio pedido, vídeo cortado em partes toca inteiro e o aviso de falha de uma fonte NNTP mostra o motivo. Os indexadores ganharam o campo Caminho da API e um teste que mostra o resultado.
O filtro de fontes tem uma pílula por addon instalado. Agregador como o AIOStreams vale como um só, e a busca NNTP aparece como Usenet.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.31) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.7) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.9)

### JOTV 1.0.30

O player do Android e Android TV melhora a abertura de fontes HTTP que redirecionam para playlists sem extensão. O app respeita os cabeçalhos informados pelo addon e identifica HLS e DASH com uma requisição comum.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.30) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.7) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.8)

### JOTV 1.0.29

O som de outra fonte ganhou o botão Ajustar sozinho. O app compara os picos de música e efeitos do vídeo com os da fonte dublada e acerta o atraso sem precisar dos botões, inclusive quando a dublagem tem um corte no começo. Ao escolher uma fonte nova como som, ele já tenta sozinho e só aplica quando tem certeza.
A Usenet ficou mais confiável. Lançamentos com nome embaralhado passam a tocar, a troca automática tenta outra fonte NNTP antes de qualquer outra e não manda mais o NZB para o debrid, e o backup passa a levar provedor e indexador. Os controles do player somem sozinhos com o vídeo tocando, as abas do Simkl voltam a mostrar o pôster, o cadeado do Android segura de verdade e o ícone do Android segue o padrão do Windows.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.29) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.7) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.8)

### JOTV 1.0.28

A troca de fonte ficou mais rápida. O link direto vai para o player sem pedido extra, o link que conecta e não manda nada desiste em uns 30 segundos, e o painel do player marca as fontes testadas naquela abertura. As fontes do AIOStreams aparecem na ordem dele, com o nome do addon de dentro, e o cartão mostra se a fonte toca por Debrid, Usenet, NNTP, P2P ou link direto. Dá para usar o cartão do JOTV, o texto do addon ou o seu modelo no estilo do formatador do AIOStreams.
Android, LG, Windows e Linux 0.2.6 ganham Usenet direto no provedor (motor NNTP próprio, com indexador Newznab e user agent editável). O Descobrir filtra por intervalo de anos, o Guia de TV não trava mais o controle ao voltar e o Android celular ganha a opção Fontes só no player.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.28) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.6) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.8)

### JOTV 1.0.27

O motor dos plugins passa a rodar em WebAssembly, com volta automática ao modo antigo onde esse recurso não existir, e um provedor lento deixa de derrubar os outros do mesmo lote. As mensagens de erro dizem o motivo, e endereços com nome que começa por número passam a ser aceitos. No Windows e no Linux 0.2.5 a página de Plugins ganha o botão Voltar.
O Roku 1.0.8 abre só com o essencial, deixa a sincronia, os canais de addon, o aviso de versão e o calendário para depois da Início e pula sozinho uma etapa que travou na abertura anterior.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.27) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.5) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.8)

### Roku 1.0.7

A abertura do canal no Roku ficou mais segura. Se uma etapa da abertura falhar, aparece uma tela com a etapa, a versão, o modelo da Roku e o erro, em vez de a TV ficar parada na logo. A Início avisa em até uns 15 segundos quando o catálogo não responde.

[Baixar o Roku 1.0.7](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.7)

### JOTV 1.0.26

O Calendário chega à TV do Android, no menu logo depois de Minha Lista, com Semana, Mês, filtros e itens ocultos pelo controle.
O botão Adicionar ao calendário do detalhe só aparece para título que ainda vai lançar, em todas as versões.
A tela de Plugins foi refeita na LG, no Windows e no Linux, com interruptor e botão Testar em cada provedor e o resultado do teste na própria linha. No Windows e no Linux 0.2.4 a loja, os catálogos e as janelas longas voltaram a rolar com o mouse.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.26) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.4) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.7)

### JOTV 1.0.25

A Início carrega as fileiras em lotes e o botão Assistir respeita o idioma, a resolução e o tempo de espera do perfil.
O guia de TV lê mais formatos de programação e organiza os horários em uma grade. A LG também ganha seleção dos trailers pelo controle.
O Calendário chega ao Android celular, às TVs LG e Samsung, ao Windows, ao Linux e ao Roku.

[Android, LG, Samsung e Windows](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.25) · [Linux x64 e ARM64](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.3) · [Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.5)

### Pôster personalizado

Em **Configurações** o **Pôster personalizado** aceita o link de um serviço como o PostersPlus, com os marcadores `{tmdb_id}`, `{imdb_id}`, `{id}`, `{type}` e
`{shape}`, e o botão **Usar o PostersPlus público** liga o servidor público dele, que responde sem chave. O modelo vale por perfil e só entra na hora de desenhar
a capa, nunca é salvo no item, na Minha Lista, no histórico, no backup nem na sincronia. Com a arte pronta o cartão não põe a faixa, a etiqueta nem o selo de
qualidade por cima, e a forma do cartão (retrato, paisagem ou quadrado) segue o que o addon informa. Se a imagem do modelo falhar, volta a arte própria. O
Continuar assistindo, o destaque e o detalhe não usam o modelo, de propósito. As coleções como as do BingeCat mostram a capa dinâmica que o servidor desenha, com o
GIF animando só no foco da Android TV e a pasta com fundo e logo. Vale no Android, na LG, na Samsung, no Windows, no Linux e no Roku (a partir do Roku OS 9.4).

### Fileiras que carregam todas as páginas

A fileira de um catálogo de addon ou de uma coleção parava nos primeiros itens quando o addon mandava 20 ou 30 por página, porque o app esperava 40 para pedir a
próxima. Agora ele segue pedindo página enquanto vierem títulos novos, para ao receber uma página repetida ou três vazias seguidas e não encerra por falha de rede.

### Melhorar imagem no Android

O player do celular e o da Android TV ganham o **Melhorar imagem**, com os ajustes Desligado, Anime e Filme (nitidez no estilo do CAS da AMD, contraste, cores e
brilho em uma passada por quadro) e o **Upscaler SGSR**, que amplia vídeo de baixa resolução em até 3 vezes. Fica desligado por padrão, só custa desempenho quando
está ligado e, se o aparelho perder quadros, o app desliga primeiro só o Upscaler e depois o efeito todo. Cada perfil guarda a própria escolha.

### Player do celular, teclas do controle e computador

No celular os controles do player ficam no centro, com voltar e avançar 10 segundos, play e, nas séries, o episódio anterior e o próximo. Play, Pause e Parar do
controle agora valem nos players de filme e de TV ao vivo da LG, da Samsung e da Android TV, inclusive com a barra de opções ou a lista de canais abertas. No
computador, o Windows e o Linux ficam pensados para o mouse (dica com o nome e o atalho, fundo ao passar, volume e barra de progresso com tempo) e o Ao Vivo deixa
de piscar, com uma grade larga e rolagem infinita. O Melhorar imagem agora também aparece no player ao vivo do computador.

### Windows 0.2.17, Linux 0.2.2 e Roku 1.0.4

O Windows 0.2.17 e o Linux 0.2.2 levam a interface nova, com tudo o que está acima. O Roku 1.0.4 ganha o pôster personalizado.

[Baixar a v1.0.39](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39) (Android, LG, Samsung e Windows), [baixar o Linux 0.2.11](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.11) e [baixar o Roku 1.0.16](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.16).

### Perfis independentes

Cada perfil agora tem os próprios **addons, plugins, catálogo e Início, TV ao vivo e debrid**, além da lista, do histórico e do progresso que já eram dele.
Ao criar um perfil dá para começar do zero ou **copiar de outro perfil** (você marca o que leva, e o debrid vem de fora porque leva as chaves), e em
Editar perfil o **Fontes e catálogo** mostra de quem é cada categoria, com Copiar de outro perfil (substituir ou somar) e **Usar o mesmo**, um vínculo vivo
que dá para desfazer. Remover um perfil que outros usam deixa uma cópia para eles, e quem já usava o app recebe a cópia do que era do aparelho na
primeira abertura.

A importação da Nuvio pergunta de qual perfil da Nuvio e para qual perfil do aparelho, e ganhou **Todos os perfis**, em que cada perfil da Nuvio vira um
perfil do JOTV com os próprios addons e plugins (os repositórios de plugins agora vêm junto, com os provedores desligados). O Stremio entra no perfil
escolhido. As sessões da Nuvio e do Stremio ficam do aparelho, não do perfil. Vale no celular, na Android TV, na LG, na Samsung, no Windows, no Linux e no Roku.

### Fontes em seções por addon

Com mais de um addon, a lista de fontes abre uma seção por addon, na ordem de Gerenciar addons como no Nuvio, e a barra de filtros ganhou duas fileiras,
**Mostrar** (idioma e qualidade) e **Addon**, com um resumo do que sobrou. O filtro passou a valer por versão, então escolher um addon abre a fonte dele,
com o idioma e a qualidade dela, e o português é reconhecido por apelido. Vale no detalhe, nos episódios e no player. O Roku ganhou a barra e os títulos de
grupo no painel do player.

### Mais melhorias da v1.0.23

O botão **Continuar** da série não exige mais fonte salva, então o progresso que chega da Nuvio, do Stremio ou do Trakt continua do ponto certo. O trailer
do destaque começa mais cedo, o controle da Samsung responde às teclas de mídia, o player do celular abre deitado, o som de outra fonte não aplica mais a
fonte errada e o Ao Vivo lê a programação que alguns addons mandam na descrição do canal. O backup agora leva addons, fontes ao vivo, catálogo e plugins do
perfil, e o backup sem segredos tira usuário e senha dos endereços das listas M3U.

### Windows 0.2.16, Linux 0.2.1 e Roku 1.0.3

O Windows 0.2.16 leva a interface nova, com tudo o que está acima. O Linux 0.2.1 corrige a janela preta que aparecia com o aviso
`Could not create default EGL display` em alguns Linux. O app confere o EGL antes de abrir e, se ele falhar, troca para a renderização por software.
O Roku 1.0.3 ganha os perfis independentes e a barra de filtros nas fontes.

[Baixar a v1.0.23](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.23) (Android, LG, Samsung e Windows), [baixar o Linux 0.2.1](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.1) e [baixar o Roku 1.0.3](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.3).

### Linux 0.2.0 com instalador completo

O Linux recebe as melhorias do Windows 0.2.15 e instaladores completos para **Intel e AMD de 64 bits** e **ARM64 ou AArch64**.
O player, os codecs, o WebKitGTK e as bibliotecas já vêm no pacote. A instalação vale para a conta atual, cria um atalho no menu
e dispensa senha de administrador, FUSE e instalação manual de dependências do aplicativo.

Foram corrigidas a inicialização do mpv com o idioma do sistema, a composição dos controles sobre o vídeo e a biblioteca GLES
ausente no modo de software. HTTP e torrent/P2P passam com vídeo real de teste, e o player passa em 16 verificações na VM EndeavourOS.
Usenet passa na resolução TorBox com respostas controladas, sem download em conta paga. O painel Melhorar imagem acompanha o atual do Windows,
com Upscaler, Filtros e Desempenho. O Linux usa OpenGL e respeita a capacidade do backend.

[Baixar o Linux 0.2.0 e ver o passo a passo](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.0).
Quem usa AppImage deve executar o novo instalador uma vez. Perfis e configurações são preservados.

### Melhorar imagem completo no Windows

O botão Melhorar imagem do player agora abre um painel com três abas, Upscaler, Filtros e Desempenho. No Upscaler o **Auto** escolhe pela
placa de vídeo, pelo vídeo e pela tela, e há os modelos **A, B, C, A+A, B+B e C+A** do Anime4K, os níveis Anime rápido e Anime qualidade,
opções para filme e série e Retrô e pixel art. No modo Avançado você monta a cadeia com 29 etapas, sobe, desce e troca o tamanho da rede
de cada uma. A aba Filtros mexe em cor, debanding, movimento suave e HDR sem precisar ampliar, e a aba Desempenho mostra quanto cada etapa
gasta por quadro. Continua **desligado por padrão** e guardado por perfil, o botão **Comparar** mostra o vídeo sem a melhoria enquanto está
apertado, e um vigia baixa a qualidade sozinho se a máquina perder quadros. O custo foi medido numa Intel UHD, e nas outras placas é
estimado. São 67 shaders com licença MIT, BSD ou LGPL, sem alteração, e o texto das licenças acompanha o instalador.

[Baixar o Windows 0.2.15](https://github.com/LucasR0cha/JOTV-Android/releases/tag/windows-v0.2.15). [O Linux 0.2.0](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.0) também recebe o painel completo, usando OpenGL.

### WeTrakr em todos os aparelhos

O WeTrakr conecta por código de dispositivo, sem digitar senha no controle. O que você começa, pausa e termina de assistir vai
para o serviço, e a Minha Lista, o que ficou pela metade e os episódios vistos voltam para o JOTV. A sincronia pergunta primeiro
o que mudou e o player avisa uma vez por evento, para gastar pouco da cota. O JOTV usa a chave de desenvolvimento do WeTrakr,
com cota diária dividida entre todos os usuários do app, e pausa as chamadas por 30 minutos quando ela acaba. Vale no celular,
na Android TV, na LG, na Samsung, no Windows, no Linux e no Roku.

### Minha Lista com 250 títulos e selo Assistido

O histórico passou de 30 para 250 títulos. Filme que você terminou (90 por cento ou mais) sai do Continuar assistindo e fica nos
salvos com o selo **Assistido**, e a série marca só o episódio. O Continuar assistindo só avança para o próximo episódio quando ele
já foi lançado, e a série volta sozinha quando sai episódio ou temporada nova. Também foi corrigida a série que aparecia duas vezes
no Continuar assistindo da LG, da Samsung, do Windows e do Linux, e segurar OK passou a remover também com controle que não repete a tecla.

### Aviso de próximo episódio que não pula o fim

No último minuto o aviso fica manual, sem contagem, e o **Cancelar** pega o foco do controle. A contagem de 10 segundos só começa
depois do fim real do vídeo. Antes o aviso podia avançar sozinho no meio dos créditos.

### Legenda forçada automática e filtros das fontes

A opção **Legenda forçada automática**, ligada por padrão, coloca sozinha a faixa forçada (só as falas em outro idioma) quando a
legenda completa não liga. O painel de fontes do player ganhou uma barra com a contagem e os filtros por qualidade e por addon. No
celular Android, a lista de fontes de um episódio agora rola por arraste. A aba Ao vivo filtra por fonte, como o Descobrir.

### Busca da Android TV pelo teclado do Google

Na busca da Android TV, OK abre o teclado do sistema, o mesmo que o app Google TV do celular usa para digitar, e o teclado do app
segue embaixo. Depois de fechar o teclado com Voltar, o OK do controle volta a funcionar no campo, em contas, PIN e addons.

### Melhorar imagem no Windows e no Linux

Botão novo no player, **desligado por padrão** e guardado por perfil, com quatro níveis. Desligado, Filmes e séries (tira as faixas de
cor dos degradês e melhora o HDR em tela comum), Anime rápido e Anime qualidade (uma rede neural amplia e limpa o desenho, bom para
anime antigo). Só gasta placa de vídeo quando a tela é bem maior que o vídeo, e um vigia baixa o nível sozinho se a máquina não
aguentar. No Windows o anime usa o ArtCNN com Vulkan e o Anime4K com D3D11, e no Linux é sempre o Anime4K. Na placa integrada em que
foi medido só o nível rápido roda liso. Os controles do player ficaram uns 20 por cento menores no Windows e no Linux, para a
fileira de botões caber em uma linha com o botão novo. Os shaders são o [Anime4K](https://github.com/bloc97/Anime4K) e o
[ArtCNN](https://github.com/Artoriuz/ArtCNN), os dois com licença MIT.

### Windows 0.2.14, Linux 0.1.4 e Roku 1.0.2

O Windows 0.2.14 e o Linux 0.1.4 levam a interface nova, com tudo o que está acima, mais o Melhorar imagem. O Roku 1.0.2 corrige as
fontes dos seriados, amplia a interface para ler da sala e ganha o WeTrakr.

[Baixar a v1.0.22](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.22) (Android, LG, Samsung e Windows), [baixar o Linux 0.1.4](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.1.4) e [baixar o Roku 1.0.2](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.2).

### Sem teste automático das fontes

Abrir as fontes de um filme fazia o app pedir um pedaço de cada uma para medir a duração e a resolução, e consultar o
debrid para marcar o que estava pronto. Em addon que resolve no debrid dele (Torrentio, AIOStreams, Comet e parecidos),
abrir o link, até só para medir, faz o addon **adicionar o torrent na sua conta**, e ela enchia de downloads que ninguém
escolheu. Agora o app **só abre o link da fonte que você escolhe**. A Melhor opção e o Assistir escolhem pelo rótulo, com
resolução e idioma, o raio de pronto só aparece quando o addon marca a fonte como pronta e fonte morta ou de outro filme
é pega na hora de tocar. Vale em todos os aparelhos.

### Sincronia do histórico com Nuvio e Stremio

Com a conta Nuvio ou Stremio ligada, o histórico fica igual nos dois sentidos o tempo todo, e não só na importação.
Assistiu no Nuvio e voltou ao JOTV, já está atualizado. Viu no JOTV, o Nuvio recebe. A sincronia vale por perfil e só liga
com ligação explícita, para o perfil infantil nunca mandar o que as crianças veem para o histórico dos pais. Vale o mais
recente de cada título, o que você removeu não volta e uma resposta vazia nunca apaga o histórico daqui. Com o Stremio,
foi confirmada por um usuário em conta real, do celular Android para a Android TV e de volta. Na LG, na Samsung, no Windows
e no Linux passou com servidor de teste.

### Boas-vindas em seis passos, foto do perfil e aba Addons oculta

Quem abre o app pela primeira vez vê boas-vindas em seis passos. Conta Nuvio ou Stremio para importar, perfil, debrid,
acompanhamento pelo Trakt, aparência e reprodução, e dá para pular tudo menos o nome. A importação do Nuvio traz o nome e a
foto do perfil, e o perfil ganha a escolha de foto, da galeria do celular ou do catálogo do Nuvio. A aba Addons pode ser
ocultada do menu, em Aparência.

### MDBList por código e avisos do player

O MDBList conecta por código de dispositivo, como o Simkl, e a chave da API virou a segunda opção. O player avisa o serviço
ao abrir, pausar, retomar e sair, e a cada 5 minutos tocando grava o ponto no serviço, então o ponto não se perde se a TV
desligar no meio do filme. Vale para MDBList, Simkl, Trakt, WeTrakr e PublicMetaDB, em todos os aparelhos. O Trakt ainda
depende do cadastro do app no Trakt.

### Som de outra fonte nas TVs e no Android

Ouvir a dublagem de uma versão sobre a imagem de outra chega à LG, à Samsung e ao Android. O motor das TVs lê MP4 e MKV,
decodifica AC3, E-AC3, DTS, TrueHD, Opus, Vorbis e FLAC, escolhe a faixa em português e resolve debrid e NZB. Se a TV for
lenta demais, ele recusa em vez de deixar a imagem parando. No Android o som de outra fonte passa a aceitar torrent com
debrid e NZB do TorBox.

### Tizen, configurações de reprodução que agora valem

Espera antes de trocar, Trocar de fonte sozinho, Subir a qualidade sozinho e Debrid só com arquivo pronto não faziam nada no
Tizen. Agora cada uma vale, e a troca automática não manda mais torrent sem arquivo pronto ao serviço.

### JOTV no Roku

O JOTV chega à TV Roku, com o mesmo visual do webOS. Tem Início, detalhe, fontes dos addons, debrid, player, busca,
Descobrir, Minha Lista, perfis e TV ao vivo. Não tem P2P sem debrid, plugins, trailer do YouTube, áudio de outra fonte,
downloads nem Chromecast. Ainda não rodou num Roku de verdade.

[Baixar o Roku 1.0.0](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.0).

### Windows 0.2.13 e Linux 0.1.3

O Windows 0.2.13 e o Linux 0.1.3 levam a interface nova, com tudo o que está acima.

[Baixar a v1.0.21](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.21) (Android, LG, Samsung e Windows) e [baixar o Linux 0.1.3](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.1.3).

### Som de outra fonte no Windows e no Linux

Ouvir a dublagem de uma versão sobre a imagem de outra agora funciona no computador. Antes, o painel Áudio
mostrava essa parte toda desligada. Agora o **Som de outra fonte** toca pelo próprio mpv, com a sincronia
ajustável de sempre. Vale qualquer som que o mpv decodifica (AAC, AC3, E-AC3, DTS) e também lista HLS. As
fontes de debrid e os arquivos NZB do TorBox são resolvidos antes, como na fonte principal. A escolha aparece
marcada na hora, trocar a fonte principal religa o som, link que falha volta o som original e a escolha fica
salva por título. Torrent P2P sem conta de debrid fica de fora, porque o motor do app abre um torrent por vez.

[Baixar o Windows 0.2.12](https://github.com/LucasR0cha/JOTV-Android/releases/tag/windows-v0.2.12) e [baixar o Linux 0.1.2](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.1.2).

### Tizen Legacy, a Samsung de 2017 em diante

O JOTV agora instala em TVs Samsung com **Tizen 3.0 ou mais novo**, de 2017 em diante. Antes o mínimo
era o Tizen 5.5, de 2020. O arquivo `JOTV-Tizen` é um só e abre no modo certo sozinho, escolhido pelo
que o navegador da TV sabe fazer e não pelo número da versão.

| Ano da TV | Tizen | Modo |
|---|---|---|
| 2017 | 3.0 | Tizen Legacy |
| 2018 | 4.0 | Tizen Legacy |
| 2019 | 5.0 | Tizen Legacy |
| 2020 em diante | 5.5 ou mais novo | Completo, como antes |

No **Tizen Legacy** a interface é a mesma, com os mesmos temas, estilos de menu, Descobrir, Coleções,
player, perfis e backup. Nos testes cada tela saiu igual à do modo completo em todas as combinações de
tema e de menu. Ficam de fora os Plugins e o P2P, que pedem recursos que esses navegadores não têm. A TV
de 2017, a mais fraca, começa com o movimento da interface reduzido, e dá para mudar em Ajustes. A TV de
2016 (Tizen 2.4) não é atendida.

O modo foi conferido no navegador que a Tizen 3.0 usa (Chromium 47), em computador, com as telas, o
controle remoto, o player e o HLS. Ainda não foi instalado numa TV Samsung de 2017.

### Descobrir com os catálogos dos seus addons

O Descobrir passa a ler os catálogos dos addons ligados e os filtros que cada um declara, como o Nuvio faz.
A escolha **TMDB · Filtros avançados** fica no topo da lista e mantém os filtros de antes. Filtro obrigatório
abre na primeira opção, a lista rola sem fim pelo avanço do próprio addon, e trocar entre Filmes e Séries
mantém o mesmo catálogo quando o addon tem os dois. O perfil infantil não vê catálogo de addon. Está no
Android (celular e TV), na LG, na Samsung, no Windows e no Linux.

Na Android TV o Descobrir e a pasta das Coleções agora têm pôsteres do mesmo tamanho grande da Início, em
qualquer Tamanho da interface e em qualquer estilo de menu.

### Opções nos cartões e nos episódios

Segurar o cartão de Continuar assistindo no celular, segurar OK na Android TV e o botão direito ou o clique
longo no computador abrem **Ir para detalhes**, **Marcar como assistido** e **Remover**. No detalhe da série,
cada episódio ganha as marcações do episódio, dos anteriores e da temporada inteira. O Verificar atualizações
foi para a seção Sobre das Configurações.

### Lista de fontes que não pula

A lista de fontes deixa de trocar de ordem a cada addon que responde. O que apareceu fica onde está, o que
chega depois entra embaixo, e a ordem de prioridade vale uma vez ao fim da busca, se você não mexeu na lista.
A busca continua em todos os addons ao mesmo tempo. Na LG, com um filme de 547 fontes, a lista mudou de
ordem uma vez em vez de dez, e o tempo em tarefas longas da tela de fontes caiu de uns 70 segundos para
menos de 7.

### Player ao vivo com mouse no computador

No Windows e no Linux, mexer o mouse no player ao vivo mostra a informação e clicar abre a lista de canais.
Os botões viram ícones redondos que mostram o nome ao passar o mouse, como no player de filmes.

### Linux 0.1.1

O Linux acompanha o Windows 0.2.11, com tudo o que está acima. [Baixar o Linux 0.1.1 e ver as notas da versão](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.1.1).

### Linux 0.1.0

O JOTV chega ao Linux com a mesma interface e os recursos do Windows 0.2.10. A primeira versão tem
pacote **Debian** e **AppImage portátil** para computadores x86_64, com X11 ou XWayland e glibc 2.35
ou mais nova. O player usa libmpv e OpenGL dentro da janela, com os mesmos controles de fontes,
legendas, velocidade, volume e marcas de tempo.

Mouse, teclado, clique direito, clique prolongado, rótulos nos ícones e remoção de Continuar
assistindo seguem o comportamento do Windows. Também entram addons, plugins, Debrid, torrent,
TV ao vivo, perfis, backup por arquivo ou Wi-Fi com PIN e avisos de atualização pelo GitHub.

[Baixar o Linux 0.1.0 e ver as notas da versão](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.1.0).

### Atualizações e backup

As Configurações avisam quando há uma versão nova para o seu aparelho e deixam escolher entre
atualizar ou deixar para depois. O backup JSON guarda seus dados fora do aplicativo e pode ser
transferido entre celular, computador e TV pela rede local. Chaves e sessões ficam fora do backup
por padrão, e a restauração pede confirmação. As ações de limpar históricos e desconectar contas
também pedem confirmação.

Sem as chaves, addon configurado, lista de canais, conta Xtream, guia e repositório de plugins vão sem o
link, porque o endereço deles pode levar senha. No mesmo aparelho a restauração completa com os links que
já estão nele. Em outro aparelho o app diz o que falta adicionar de novo, e os favoritos de canais só
voltam se a lista já estiver nele. As imagens e os vídeos das coleções vão com o endereço inteiro, então
confira se algum deles tem chave antes de compartilhar o arquivo. Para levar tudo para um aparelho seu,
ligue **Incluir chaves e sessões** e guarde bem o arquivo.

### Plugins mais rápidos

Os provedores ativos agora são consultados em paralelo, com até 32 buscas ao mesmo tempo, e cada fonte entra na lista assim que chega, sem esperar os provedores mais lentos. A inicialização ficou mais leve, porque poucos motores isolados atendem várias buscas, e as respostas ficam num cache curto (30 segundos, ou 2 segundos quando a busca volta vazia). Os provedores e as configurações foram preservados. Quem já usava plugins passa para **Buscar em paralelo** uma vez, e em Preferências dá para voltar para um ou dois de cada vez. Os tempos foram medidos só em testes controlados, com provedores simulados, no navegador e num emulador Android, e não em TV nem em celular reais.

### Plugins

O JOTV agora aceita plugins. Em Configurações, Plugins, você adiciona por link repositórios de provedores no formato do Nuvio, e as fontes deles entram na lista de fontes e no player como as dos addons. O gerenciador começa **vazio**. O JOTV não traz, não indica e não instala plugin nenhum, e cada pessoa cola só os links que quiser (no perfil adulto). O gerenciador existe no Android, na LG, na Samsung, no Windows e no Linux.

Aceita três formatos.

- Repositório JavaScript no formato do Nuvio, com `scrapers`, `providers` ou `plugins` no manifesto, pelo endereço do GitHub ou pelo link direto do JSON
- Arquivo JavaScript individual
- Addon Stremio, que segue para o gerenciador de addons

Provedor novo começa desligado. Cada um tem ativação, configurações próprias (as senhas ficam mascaradas), teste de carregamento e teste de fontes. A lista tem busca e filtros, ordem de prioridade, atualização individual ou em conjunto com conferência diária, pausa, remoção e **backup** dos links, da ordem e da ativação (as configurações dos provedores não entram). Os cabeçalhos HTTP e as legendas externas acompanham a reprodução.

O código do plugin roda isolado, num QuickJS dentro de um Worker, sem acesso ao DOM, ao armazenamento do app, a arquivos nem a processos. Cada execução tem 48 MiB de memória, até 120 segundos, 80 chamadas de rede e 24 MiB de respostas. No Android, no Windows e no Linux, e na LG com o serviço do app ativo, as chamadas de rede feitas pelo código do plugin só alcançam endereços públicos, com o DNS e cada redirecionamento conferidos. Na Samsung (e na LG quando o serviço do app não responde) o navegador da TV faz a conexão, e a conferência vale só para o endereço escrito, então um redirecionamento ou um nome que aponte para a rede de casa não é barrado. O vídeo e as legendas que o plugin indica são baixados pelo player do app, como nos addons, sem essa conferência. O plugin também recebe o ID do título, as configurações do provedor e a chave do TMDB do app. Plugin é código de terceiros, então instale só de quem você confia.

Extensões CS3, que usam código nativo do Android, não rodam. Na Samsung o navegador da TV barra alguns pedidos e cabeçalhos, e por isso alguns provedores podem não tocar lá.

### Guia de canais dentro do player ao vivo

Na TV ao vivo, a lista de canais e o guia de programação abrem por cima do vídeo, sem sair do player. Na Android TV dá para filtrar por favoritos, recentes, fonte e grupo, buscar pelo nome do canal ou do programa, trocar de canal pelo CH+ e CH- ou digitando o número e apertar 0 para voltar ao canal anterior. Os addons com canais ao vivo agora entram na TV ao vivo como uma fonte **Addon ao vivo**. O guia também chegou à LG, à Samsung, ao Windows e ao Linux.

### Roda também no emulador de computador

O app fechava sozinho ao tocar uma fonte de torrent no MuMu, no MEmu, no BlueStacks e em emuladores parecidos. O pacote agora leva só código ARM e roda pela tradução do próprio emulador. Quando um aparelho não tem o motor de torrent, a fonte falha e o player tenta a próxima, sem derrubar o app.

### Início mais leve no Android

O app vem com um perfil de compilação, então o código roda compilado em vez de interpretado. Os pôsteres deixam de refazer o desenho à toa, o cartão parado vira uma textura só e o destaque troca com menos trabalho. O trailer do destaque toca em 720p H.264 e sem áudio, para não pesar na TV. Em Configurações, Diagnóstico, o **Medidor de quadros** mostra no canto da tela os quadros por segundo e de onde vem o tempo, para medir no seu aparelho.

### Tamanho da interface na TV

Em Configurações, Aparência, cada perfil escolhe o **Tamanho da interface** entre Padrão, Médio e Grande. Aumenta o texto, os cartões e as margens juntos, e serve para TV pequena ou vista de longe.

### Lista de fontes com todos os addons

A lista de fontes mostra resultados de todos os addons já na primeira página. Antes, um addon de torrent com muitos resultados ficava na frente e escondia os dos addons de baixo.

### Seu catálogo, mais fácil de configurar

As Configurações abrem com **Seu catálogo**, cinco cartões que mostram o estado de cada coisa e já trazem o botão da próxima ação. Entrou no Nuvio ou no Stremio, o **Trazer tudo** aparece no próprio cartão, e o painel **O que veio** mostra o que chegou e o motivo de cada parte que não veio. Na **Minha Início** a linha inteira liga e desliga, o modo **Mover** troca a ordem (na TV pelas setas, no celular por Para o topo e Para o fim), e dá para renomear, escolher o destaque em lista e **Voltar ao padrão** com Desfazer. Cada addon tem o painel **Fileiras**, e o addon novo entra com as 10 primeiras fileiras para a Início não encher de uma vez. A Início vazia ensina o caminho, com Ligar sugestões, Explorar addons e Organizar a Início.

<p align="center">
  <img src="docs/readme/tv-minha-inicio.jpg" alt="Minha Início na TV com a lista de fileiras, o resumo ao lado e os botões Mover e Renomear" width="100%">
</p>

### Torrent sem debrid também na TV LG, no Windows e no Linux

Fonte de torrent agora toca direto na **TV LG** (webOS recente, que roda Node 20 no serviço do app) e no **Windows e Linux**, sem conta de debrid, como o Android já fazia. O vídeo começa enquanto baixa e só o arquivo escolhido é baixado. Na LG o motor fica na memória, não grava no disco e não envia nada. No Windows e no Linux tudo é apagado ao parar e o envio fica limitado a 2 MB/s. A espera depende de ter gente compartilhando o torrent. Na Samsung o P2P é **experimental** e vem desligado, e com debrid o torrent pronto continua tocando na hora.

### Menus à sua escolha

Em Configurações, Aparência, cada perfil escolhe o menu da TV e do computador. **Lateral** é o de sempre, **Superior** é uma barra no alto, com uma fileira inteira na Início e a seguinte espiando embaixo para mostrar que há mais listas, e **Oculto** esconde a lateral até você ir para o lado esquerdo (no Windows e no Linux, o mouse na borda esquerda também abre).

### Mais leve na LG

A Início e a troca de tela ficaram mais rápidas na LG, porque as fileiras fora da tela e as telas escondidas deixam de refazer o layout a cada passo. Na 55QNED70, medido com teclas automáticas, trocar de fileira ficou perto de duas vezes mais rápido e a volta do detalhe para a Início, no pior caso, caiu de cerca de 2 s para 0,2 s.

### Coleções no formato do Nuvio

Pastas temáticas na Início, como Marvel, Pixar, uma franquia, um canal de streaming ou a obra de um
diretor. Cada pasta junta catálogos de addon e listas do TMDB e abre com uma aba por fonte e a aba
**Tudo**, que intercala as fontes sem repetir título. No celular dá para criar e editar tudo. Na TV as
coleções chegam pela **conta Nuvio**, por **link** ou **colando o JSON**, que é o mesmo arquivo do
Nuvio, então entra e sai igual.

<p align="center">
  <img src="docs/readme/tv-colecao-inicio.jpg" alt="Fileira de coleção na Início da TV com as pastas Marvel, Pixar, Lucasfilm e Walt Disney" width="100%">
</p>

<p align="center">
  <img src="docs/readme/tv-colecao-pasta.jpg" alt="Pasta Marvel aberta na TV com as abas Tudo, Marvel, Vingadores e Homem-Aranha" width="100%">
</p>

### Fontes que se explicam

Cada versão do vídeo vira um cartão com resolução, HDR, Dolby Vision, Atmos, canais de áudio e
idioma (Dublado, Legendado, Dual áudio). O app testa as fontes antes de tocar, marca a **melhor
opção**, junta o mesmo arquivo achado em addons diferentes e passa para a próxima quando uma falha.

<p align="center">
  <img src="docs/readme/tv-fontes.jpg" alt="Lista de fontes na TV com selos 4K, HDR10, Dolby Atmos e Dual áudio" width="100%">
</p>

### TV ao vivo

Listas **M3U**, contas **Xtream** e addons com canais, com guia de programação **XMLTV**,
categorias, favoritos, recentes e busca de canal. No player, o **guia de canais** abre por cima do
vídeo, com a lista e a programação, e o CH+ e o CH- trocam de canal.

<p align="center">
  <img src="docs/readme/tv-ao-vivo.jpg" alt="Grade de canais ao vivo na TV com categorias" width="100%">
</p>

### E mais

| | |
|---|---|
| **Início do seu jeito** | Ligue, desligue, reordene e renomeie cada fileira, escolha de onde vem o destaque e transforme catálogos de addon em fileiras. Dá até para desligar as Sugestões do JOTV e deixar só os seus addons, e o Voltar ao padrão tem Desfazer. |
| **Contas Stremio e Nuvio** | Entre por e-mail ou pelo QR code e use o Trazer tudo para buscar addons, Minha Lista, o que você estava assistindo, coleções e as chaves de debrid. O QR é gerado no próprio aparelho e o painel O que veio mostra o resultado de cada parte. |
| **Debrid** | Real-Debrid, TorBox e Premiumize. Fonte de torrent que já está pronta no debrid vira link direto e toca na hora, com um raio na lista indicando o que está pronto. |
| **Legenda no seu idioma** | 53 idiomas, começando no português do Brasil, e a opção de a legenda já entrar ligada. O app prefere a legenda do próprio vídeo e completa com o OpenSubtitles e com as legendas dos addons. |
| **Torrent sem debrid** | O Android, o Windows, o Linux e a LG webOS recente têm motor P2P próprio e o vídeo começa enquanto baixa. Na Samsung o P2P é experimental e vem desligado. Com debrid, o torrent pronto toca na hora. |
| **Loja com mouse** | No Windows, no Linux e com o Magic Remote da LG, o clique escolhe o addon e cada cartão tem o próprio botão Instalar, Configurar ou Instalado. Passar o mouse por cima não troca mais a ficha. |
| **Login com QR na TV** | O login por código do Stremio, do Nuvio, do Real-Debrid e do TorBox mostra o QR ao lado do código. É só apontar a câmera do celular. |
| **Player novo no celular** | Controles na base da tela, como na TV, com botões maiores para o toque e espaço certo para a fonte ampliada do sistema. |

## Galeria

As capturas usam dados públicos do TMDB e fontes de demonstração. Cada legenda diz o recurso que aparece.

### Na TV (LG webOS, Samsung Tizen e Roku)

Versões próprias para **LG webOS** e **Samsung Tizen** (da TV de 2017 em diante, com o modo Tizen Legacy), leves e
feitas para o controle remoto. O Roku tem o mesmo visual, escrito em BrightScript. As telas abaixo são do webOS.

<table>
  <tr>
    <td width="50%"><img src="docs/readme/tv-inicio.jpg" alt="Início da TV com destaque em tela cheia e a fileira Em alta"><br><b>Início</b><br><sub>Destaque em tela cheia que acompanha o título em foco, com trailer opcional, e as fileiras do TMDB.</sub></td>
    <td width="50%"><img src="docs/readme/tv-detalhe.jpg" alt="Detalhe de um filme na TV com logo e botões"><br><b>Detalhe</b><br><sub>Logo do título, nota, classificação, sinopse e o Assistir que já sabe a melhor fonte.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-fontes.jpg" alt="Fontes em seções por addon com filtros e selos 4K, HDR10, Atmos e Dual áudio"><br><b>Fontes por addon</b><br><sub>Uma seção por addon, filtros Mostrar e Addon e selos de 4K, HDR10, Atmos e Dual áudio.</sub></td>
    <td width="50%"><img src="docs/readme/tv-busca.jpg" alt="Busca com teclado na tela e resultados"><br><b>Busca</b><br><sub>Teclado na tela pensado para o controle e buscas recentes.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-descobrir.jpg" alt="Tela Descobrir com filtros e grade"><br><b>Descobrir</b><br><sub>Filtros de conteúdo, ordem, gênero, ano, classificação e nota mínima, ou os catálogos e filtros dos seus addons.</sub></td>
    <td width="50%"><img src="docs/readme/tv-fileiras.jpg" alt="Painel Fileiras de um addon com busca e filtro por tipo"><br><b>Fileiras do addon</b><br><sub>O painel Fileiras escolhe quais catálogos do addon aparecem na Início, com busca e o filtro Mostrar tipo.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-colecao-inicio.jpg" alt="Fileira de coleção Estúdios na Início"><br><b>Coleções na Início</b><br><sub>Fileira de pastas temáticas, como Marvel, Pixar, Lucasfilm e Walt Disney.</sub></td>
    <td width="50%"><img src="docs/readme/tv-colecao-pasta.jpg" alt="Pasta Marvel aberta com abas"><br><b>Pasta de coleção</b><br><sub>Uma aba por fonte e a aba Tudo, que junta os títulos sem repetir.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-minha-inicio.jpg" alt="Minha Início com a lista de fileiras, Mover e Renomear"><br><b>Minha Início</b><br><sub>Ligue, desligue, mova e renomeie cada fileira, com o resumo ao lado.</sub></td>
    <td width="50%"><img src="docs/readme/tv-perfis.jpg" alt="Seletor de perfis com perfil infantil"><br><b>Perfis</b><br><sub>Cada perfil com a própria lista e o próprio histórico, e o perfil infantil.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-ao-vivo.jpg" alt="Aba Ao vivo com canais, categorias e programa atual"><br><b>TV ao vivo</b><br><sub>Canais por categoria, programa atual com barra de progresso e o botão Guia de TV.</sub></td>
    <td width="50%"><img src="docs/readme/tv-ao-vivo-guia.jpg" alt="Guia de TV em grade com a programação por canal"><br><b>Guia de TV</b><br><sub>Programação em grade, por canal e por horário, lida do XMLTV e dos addons.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-player-audio.jpg" alt="Painel Áudio com som de outra fonte em seções por addon"><br><b>Som de outra fonte</b><br><sub>Ouça a dublagem de uma versão sobre a imagem de outra, com a lista separada por addon e o selo DUB.</sub></td>
    <td width="50%"><img src="docs/readme/tv-player-som.jpg" alt="Player com o painel Ajustes de som"><br><b>Ajustes de som</b><br><sub>Amplificação até 200 por cento, normalização, realce de diálogos, modo noturno e limitador.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-player-legenda.jpg" alt="Painel de legendas com Ajustar sozinho resolvido"><br><b>Legenda e sincronia</b><br><sub>O Ajustar sozinho acerta o atraso da legenda e avisa o resultado, aqui uma legenda atrasada 2,4 segundos.</sub></td>
    <td width="50%"><img src="docs/readme/tv-calendario.jpg" alt="Calendário semanal com séries da Minha Lista"><br><b>Calendário</b><br><sub>Semana com as séries da Minha Lista e os selos Novo episódio, Nova temporada e Estreia.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/tv-plugins.jpg" alt="Tela de Plugins com repositório e provedores"><br><b>Plugins</b><br><sub>Repositório de demonstração com quatro provedores, dois ativados, cada um com interruptor e teste.</sub></td>
    <td width="50%"><img src="docs/readme/tv-configuracoes.jpg" alt="Configurações rolada até a seção Reprodução"><br><b>Configurações</b><br><sub>Reprodução, Seu catálogo, contas, TV ao vivo, addons e debrid, com o resumo ao lado.</sub></td>
  </tr>
</table>

### Na Android TV

O mesmo APK do celular, com telas próprias para o controle remoto.

<table>
  <tr>
    <td width="50%"><img src="docs/readme/atv-inicio.jpg" alt="Início da Android TV com menu lateral e destaque"><br><b>Início</b><br><sub>Menu lateral, destaque em tela cheia e a fileira Últimos trailers.</sub></td>
    <td width="50%"><img src="docs/readme/atv-detalhe.jpg" alt="Detalhe com a sinopse cortada em foco"><br><b>Detalhe</b><br><sub>A sinopse cortada recebe foco, e o OK abre o texto inteiro.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/atv-sinopse.jpg" alt="Painel lateral com a sinopse inteira"><br><b>Sinopse inteira (novo na 1.0.36)</b><br><sub>Painel lateral com a sinopse completa, aberto pelo OK.</sub></td>
    <td width="50%"><img src="docs/readme/atv-fontes.jpg" alt="Lista de fontes de um addon com filtros"><br><b>Fontes</b><br><sub>Versões do mesmo título com selos de qualidade e áudio, e filtros por idioma e resolução.</sub></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/atv-busca.jpg" alt="Busca da TV com teclado na tela"><br><b>Busca</b><br><sub>Teclado na tela, com o teclado do Google disponível ao apertar OK no campo.</sub></td>
    <td width="50%"></td>
  </tr>
</table>

### No celular

O mesmo visual da TV, feito para o toque, com a barra em cápsula embaixo. Tem tudo o que a TV tem e
mais o editor de coleções, downloads, Chromecast e Picture in Picture. No player, os controles ficam no centro da tela e o Melhorar imagem é opcional.

<p align="center">
  <img src="docs/readme/celular.jpg" alt="Cinco telas do JOTV no celular" width="100%"><br>
  <sub>Início com destaque, fileiras, detalhe com a sinopse inteira, lista de fontes e Configurações em Reprodução</sub>
</p>

<table>
  <tr>
    <td width="20%"><img src="docs/readme/celular-inicio.jpg" alt="Início do celular com destaque e botão Assistir"><br><sub><b>Início</b><br>Destaque com o botão Assistir.</sub></td>
    <td width="20%"><img src="docs/readme/celular-fileiras.jpg" alt="Fileiras com selos 4K, HDR e DUB"><br><sub><b>Fileiras</b><br>Últimos trailers e Tops do Momento, com selos de qualidade e idioma.</sub></td>
    <td width="20%"><img src="docs/readme/celular-detalhe.jpg" alt="Detalhe com a sinopse inteira aberta"><br><sub><b>Sinopse inteira</b><br>Toque na sinopse para abrir e fechar o texto.</sub></td>
    <td width="20%"><img src="docs/readme/celular-fontes.jpg" alt="Lista de fontes com selos"><br><sub><b>Fontes</b><br>Quatro versões com selos 4K, HDR10, Atmos, Dublado e Legendado.</sub></td>
    <td width="20%"><img src="docs/readme/celular-reproducao.jpg" alt="Configurações de Reprodução com Voltar no vídeo sem esperar ligado"><br><sub><b>Reprodução</b><br>Voltar no vídeo sem esperar, ligado por padrão no celular.</sub></td>
  </tr>
</table>

### Capturas do Windows

<table>
  <tr>
    <td width="33%"><img src="docs/readme/pc-inicio.jpg" alt="Início do JOTV no Windows"><br><sub><b>Início</b><br>Destaque, menu lateral e fileiras no app do Windows 0.2.28.</sub></td>
    <td width="33%"><img src="docs/readme/pc-detalhe.jpg" alt="Fontes agrupadas por addon no Windows"><br><sub><b>Fontes</b><br>Filtros Mostrar e Addon e cartões agrupados por addon.</sub></td>
    <td width="33%"><img src="docs/readme/pc-configuracoes.jpg" alt="Configurações no Windows com Seu catálogo e Perfis"><br><sub><b>Configurações</b><br>Seu catálogo (Minha Início, Nuvio, Stremio, Addons, Plugins e Coleções), Perfis e o resumo.</sub></td>
  </tr>
</table>

### Capturas da Samsung

<table>
  <tr>
    <td width="50%"><img src="docs/readme/samsung-inicio.jpg" alt="Início do JOTV numa TV Samsung Tizen"><br><b>Início</b><br><sub>Início da versão 1.3.38 num emulador de TV Samsung com Tizen 10.</sub></td>
    <td width="50%"><img src="docs/readme/samsung-detalhe.jpg" alt="Detalhe com sinopse inteira e fontes na Samsung"><br><b>Detalhe e fontes</b><br><sub>Sinopse inteira, botões e a lista de fontes com filtros.</sub></td>
  </tr>
</table>

### Capturas do JOTV Nativo para Samsung

<table>
  <tr>
    <td width="50%"><img src="docs/readme/samsung-nativo-inicio.jpg" alt="Início do JOTV Nativo numa TV Samsung"><br><b>Início</b><br><sub>Início da versão 0.1.0 num emulador de TV Samsung de 2018 (Tizen 4.0).</sub></td>
    <td width="50%"><img src="docs/readme/samsung-nativo-detalhe.jpg" alt="Detalhe com o ponto salvo e as fontes no JOTV Nativo"><br><b>Detalhe e fontes</b><br><sub>Continuar do ponto salvo e a lista de fontes com filtros.</sub></td>
  </tr>
</table>

## No Windows

O mesmo app da TV no computador, leve e em tela cheia, com o vídeo tocando no mpv e os controles do
player iguais aos da TV. Funciona com teclado (setas, Enter e Esc) e com mouse. Para sair da tela
cheia, aperte F11 ou leve o mouse ao topo da tela, que aparecem os botões de sair da tela cheia,
minimizar e fechar. Torrent toca sem debrid pelo motor P2P embutido, e os menus Lateral, Superior e
Oculto funcionam com o mouse. O botão Melhorar imagem do player abre um painel completo para ampliar e limpar a imagem com shaders no mpv, com o Auto, os modelos do Anime4K, filtros de cor e o Comparar, desligado por padrão. Desde o 0.2.17 a interface é pensada para o mouse, com dica ao passar, fundo no lugar do zoom, volume e barra de progresso com tempo.

## No Linux

O mesmo visual e os mesmos controles de computador do Windows 0.2.17, com player libmpv integrado por OpenGL.
Teclado, mouse, clique direito, volume na tela, rótulos das ações e o painel completo Melhorar imagem acompanham a versão.
F11 ou Alt+Enter alternam a tela cheia, e a barra no topo permite minimizar e fechar.

Os instaladores completos para x64 e ARM64 levam player, codecs e bibliotecas e criam um atalho na conta atual.
Não precisam de FUSE nem de instalação manual das dependências do aplicativo. Os pacotes Debian continuam disponíveis
para amd64 e arm64 e usam bibliotecas da distribuição. Addons, plugins, perfis, Minha Lista, histórico, coleções,
preferências e backup JSON permanecem compatíveis. O atualizador distingue formato e arquitetura.

Na 0.2.2 o Ao Vivo deixa de piscar e a interface é pensada para o mouse, como no Windows 0.2.17.
Na 0.2.1 o app confere o EGL antes de abrir e, se o EGL do sistema não abrir, usa a renderização por software em vez de deixar a janela preta.
Na 0.2.0, HTTP e torrent/P2P passam com vídeo real de teste. A janela nativa passa em 16 verificações em 720p, 1080p e na VM EndeavourOS.
Instalação, abertura e desinstalação passam em Ubuntu 22.04, Ubuntu 20.04, Alpine 3.22 e Ubuntu ARM64 emulado.
Usenet é validado com respostas controladas do TorBox. ARM64 físico, todas as GPUs, áudio físico ou multicanal,
HDMI e HDR permanecem fora da cobertura. É necessário um desktop com X11 ou XWayland.

## No Roku

O mesmo visual do webOS na TV Roku, escrito em BrightScript. Funciona pelo controle remoto, com a barra lateral, a Início com
destaque, o detalhe com as fontes dos seus addons e o player do Roku com legenda, escolha de áudio e retomada de onde parou. O
debrid (Real-Debrid, TorBox e Premiumize) transforma o torrent pronto em link direto. O Roku não roda JavaScript nem motor de
torrent, então ficam de fora o P2P sem debrid, os plugins, o trailer do YouTube, o áudio de outra fonte, os downloads e o
Chromecast. Para torrent use um addon com debrid. Desde a 1.0.14 o canal volta a abrir na TV e recebe o link do addon pelo celular. A 1.0.15 grava a pausa na hora e inclui o Calendário, melhorias na seleção de fontes, aviso de atualização e a troca de fonte que guarda o ponto. A instalação do ZIP é feita pelo modo desenvolvedor.

## Tudo o que o app faz

Quando não há aviso, o recurso vale em todos os aparelhos. Nas tabelas, **Todos** quer dizer Android (celular e TV), LG, Samsung, Windows, Linux e Roku, e **Todos, menos o Roku** deixa o Roku de fora. O Roku não roda JavaScript nem motor de torrent, e tem a lista própria no fim desta seção.

<details open>
<summary><b>Catálogo e Início</b></summary>

| Recurso | Onde vale |
|---|---|
| Início com destaque em tela cheia que acompanha o título em foco, trailer opcional sem som depois de alguns segundos, Continuar assistindo e Novos episódios | Todos (no Roku sem o trailer e sem Novos episódios) |
| Fileiras de tendências, populares, nos cinemas, lançamentos do ano, trailers e gêneros, todas do TMDB, carregadas em lotes | Todos (no Roku sem a fileira de trailers) |
| Início do seu jeito (Minha Início). Liga, desliga, move e renomeia cada fileira, escolhe de onde vem o destaque, desliga as Sugestões do JOTV e tem Voltar ao padrão com Desfazer | Todos, menos o Roku |
| Layout da Início e do catálogo que o BingeCat grava na conta Nuvio (Início, modelo de pôster e estilo do cartão) | Android celular e web (LG, Samsung, Windows, Linux) |
| Descobrir com filtros de conteúdo, ordem, gênero, ano (e intervalo de anos), classificação e nota mínima, ou com os catálogos e filtros dos addons ligados | Todos (no Roku sem os catálogos dos addons) |
| Busca de filmes e séries com buscas recentes. Na Android TV, OK abre o teclado do Google | Todos |
| Minha Lista e histórico de até 250 títulos, com selo Assistido. O Continuar assistindo só avança para o episódio já lançado e a série volta quando sai episódio ou temporada nova | Todos |
| Calendário de lançamentos, com Semana e Mês, filtros e selos Novo episódio, Nova temporada e Estreia | Todos |
| Coleções no formato do Nuvio, em pastas com abas e aba Tudo, por conta Nuvio, link ou JSON. O editor completo e a exportação ficam no celular | Todos, menos o Roku (editor só no celular) |
| Pôster personalizado por modelo de link, como o PostersPlus, por perfil | Todos (Roku a partir do Roku OS 9.4) |

</details>

<details>
<summary><b>Detalhe</b></summary>

| Recurso | Onde vale |
|---|---|
| Elenco, temporadas, episódios, recomendações e a franquia do filme | Todos |
| Logo do título em português quando existe, notas com vírgula e classificação indicativa do Brasil | Todos |
| Sinopse inteira. No celular, toque para abrir e fechar. Na Android TV, OK na sinopse cortada abre um painel lateral | Android |
| Opções nos cartões e episódios, com Ir para detalhes, Marcar como assistido e Remover, e marcação do episódio, dos anteriores e da temporada | Todos, menos o Roku |
| Botão Adicionar ao calendário, só para título que ainda vai lançar | Todos |

</details>

<details>
<summary><b>Fontes, addons e debrid</b></summary>

| Recurso | Onde vale |
|---|---|
| Cada versão do vídeo vira um cartão com resolução, HDR, Dolby Vision, Atmos, DTS, canais de áudio e idioma (Dublado, Legendado, Dual áudio) | Todos |
| Lista de fontes em seções por addon, na ordem de Gerenciar addons, com filtros Mostrar (idioma e qualidade) e Addon, e a mesma versão achada em vários addons juntada num cartão | Todos |
| Escolha automática da melhor fonte pelo idioma e pela qualidade máxima, ou pela ordem dos addons (Assistir escolhe por) | Todos |
| O app só abre o link da fonte que você escolhe, sem teste automático que adicione torrent na sua conta de debrid | Todos |
| Troca automática para a próxima fonte quando uma falha, continuando do mesmo ponto, link mudo desiste em uns 30 segundos e o painel marca as fontes testadas | Todos |
| Subir a qualidade sozinho, desligado por padrão. Mede até 3 fontes de link direto com resolução maior e troca uma vez sem perder o ponto, sem abrir link com sinal de debrid | Android, LG e Samsung |
| Fontes na página do filme e da série. Desligada, a página do título esconde a lista e o Assistir abre o player direto | Android celular e Android TV |
| Formatador do cartão no estilo do AIOStreams (cartão do JOTV, texto do addon ou modelo seu) e indicação de como toca (Debrid, Usenet, NNTP, P2P ou link direto) | Todos |
| Gerenciador de addons com ordem de prioridade, liga e desliga, Tornar preferido e Loja com o catálogo da comunidade | Todos, menos o Roku |
| Configuração no site do addon, com QR code para configurar pelo celular e levar o link pronto para a TV | Todos, menos o Roku |
| Enviar pelo celular. A TV mostra um endereço e um PIN, você cola o link do addon no celular ou no computador da mesma rede, e a TV só instala depois do OK | Roku |
| Catálogos dos addons viram fileiras da Início, com o painel Fileiras (busca e Mostrar tipo). O app começa sem addon nenhum | Todos |
| Real-Debrid (por código ou chave), TorBox e Premiumize. Torrent pronto no debrid vira link direto, com um raio na lista | Todos |
| Torrent sem debrid, com motor P2P próprio e o vídeo tocando enquanto baixa | Android, LG recente, Windows e Linux (Samsung experimental e desligado, Roku sem P2P) |
| Usenet direto no provedor NNTP, com indexadores Newznab, prioridade de 1 a 5, resultados iguais juntados e troca de cópia em erro | Todos, menos o Roku |

</details>

<details>
<summary><b>Plugins</b></summary>

| Recurso | Onde vale |
|---|---|
| Gerenciador em Configurações, Plugins (perfil adulto), que começa vazio e só instala o que você colar | Android, LG, Samsung (não no Tizen Legacy), Windows e Linux |
| Repositório JavaScript no formato do Nuvio, arquivo JavaScript individual ou addon Stremio | Idem |
| Provedor novo começa desligado, com interruptor, configurações próprias, Testar, busca, filtros, ordem, atualização e backup | Idem |
| Busca em paralelo (até 32 ao mesmo tempo), motor QuickJS em WebAssembly e código isolado, com limites de memória, tempo, rede e dados | Idem |

</details>

<details>
<summary><b>Player</b></summary>

| Recurso | Onde vale |
|---|---|
| Pula a abertura que você já pulou uma vez e passa para o próximo episódio sozinho, com aviso manual no último minuto | Todos, menos o Roku |
| Pular abertura e encerramento sozinho, desligado por padrão, com o resumo ainda no botão | Android, LG e Samsung |
| Voltar no vídeo sem esperar. O trecho que já tocou fica guardado enquanto o player está aberto (ligado por padrão no celular, desligado na Android TV) | Android. Windows e Linux sempre |
| Melhorar imagem. No Windows e no Linux, painel com Upscaler (Anime4K e ArtCNN), Filtros e Desempenho. No Android, os ajustes Desligado, Anime e Filme e o Upscaler SGSR | Android, Windows e Linux (desligado por padrão) |
| Controles no centro da tela, voltar e avançar 10 segundos e, nas séries, episódio anterior e próximo | Android celular |
| Prévia em miniatura ao arrastar a barra, Chromecast, Picture in Picture e controle pela tela bloqueada ou pelo fone | Android celular |
| Teclas Play, Pause e Parar do controle valem nos players de filme e de TV ao vivo | LG, Samsung e Android TV |
| Download para assistir sem internet e DNS seguro da Cloudflare nos links de vídeo | Android celular |
| Avisos de início, pausa e fim ao serviço de acompanhamento ligado, e o ponto gravado a cada 5 minutos | Todos |

</details>

<details>
<summary><b>Legendas e sincronia</b></summary>

| Recurso | Onde vale |
|---|---|
| Legenda em 53 idiomas, começando no português do Brasil, com tamanho, fundo e atraso ajustáveis. O app prefere a legenda do vídeo e completa com o OpenSubtitles e com as dos addons | Todos |
| Legenda forçada automática, ligada por padrão, quando a legenda completa não liga | Todos, menos o Roku |
| Ajustar sozinho. Compara a legenda de fora com a embutida do MKV e acerta o atraso e a velocidade com um toque, e o ajuste fino à mão tem passo de 0,1 s e Voltar ao tempo original | Todos, menos o Roku |
| Ajuste salvo para aquela fonte e aquela legenda | Todos, menos o Roku |
| Fonte própria da legenda, por arquivo .ttf ou .otf do aparelho | Android |

</details>

<details>
<summary><b>Som de outra fonte e Ajustes de som</b></summary>

| Recurso | Onde vale |
|---|---|
| Som de outra fonte. Assista uma versão ouvindo a dublagem de outra, com a lista separada por addon e plugin, a escolha salva por título e volta ao som original se o link falhar | Todos, menos o Roku |
| Ajustar sozinho do som, primeiro pelos horários da legenda embutida e, sem legenda, comparando os picos de som | Todos, menos o Roku |
| Nas TVs, decodificação de AC3, E-AC3, DTS, TrueHD, Opus, Vorbis e FLAC em WebAssembly, com versão em JavaScript puro nas TVs de 2020 | LG e Samsung |
| Idioma do áudio. O player abre na faixa do idioma escolhido | Todos, menos o Roku |
| Ajustes de som, com amplificação até 200 por cento, normalização, realce de diálogos, modo noturno e limitador | Todos, menos o Roku |

</details>

<details>
<summary><b>TV ao vivo e guia</b></summary>

| Recurso | Onde vale |
|---|---|
| Listas M3U, contas Xtream e addons com canais (fonte Addon ao vivo). A aba Ao vivo só aparece depois que você cadastra uma fonte | Todos |
| Guia de programação XMLTV (inclusive .gz no celular e na LG) em grade, com a programação que os addons mandam | Todos, menos o Roku |
| Guia EPG avulso. Em Adicionar fonte, o endereço de um guia XMLTV põe a programação nos canais das outras fontes | Android |
| Categorias, favoritos, recentes, busca de canal e filtro por fonte | Todos, menos o Roku |
| Guia de canais dentro do player, com a lista e a programação por cima do vídeo, CH+ e CH-, número do canal e 0 para voltar ao anterior | Android TV, LG, Samsung, Windows e Linux |
| Favoritos de canais Xtream e fontes de Ao vivo que vão junto no backup | Todos, menos o Roku |

</details>

<details>
<summary><b>Perfis, contas e sincronia</b></summary>

| Recurso | Onde vale |
|---|---|
| Vários perfis, cada um com Minha Lista, histórico, progresso, preferências, addons, plugins, catálogo, TV ao vivo e debrid próprios | Todos |
| Copiar de outro perfil ou Usar o mesmo, e foto do perfil da galeria ou do catálogo do Nuvio | Todos (no Roku sem a foto do perfil) |
| Perfil infantil que só mostra animação e família e bloqueia título acima de 12 anos, com PIN dos pais (o PIN não existe no Roku) | Todos |
| Contas Stremio e Nuvio por e-mail ou QR code, com Trazer tudo (addons, Minha Lista, progresso, coleções e chaves de debrid) e o painel O que veio | Todos, menos o Roku |
| Importar todos os perfis da Nuvio, cada um virando um perfil do JOTV | Todos, menos o Roku |
| Histórico igual nos dois sentidos com Nuvio e Stremio, por perfil e com ligação explícita | Todos, menos o Roku |
| WeTrakr, MDBList, Simkl e PublicMetaDB, por código de dispositivo, e o Trakt (que depende do cadastro do app no Trakt), trazendo Minha Lista, o que ficou pela metade e os episódios vistos | WeTrakr em Todos, os outros menos o Roku |
| Boas-vindas em seis passos na primeira abertura, que dá para pular | Todos, menos o Roku |

</details>

<details>
<summary><b>Backup, aparência e atualização</b></summary>

| Recurso | Onde vale |
|---|---|
| Backup JSON que leva addons, fontes ao vivo, catálogo, plugins, layout da Início, favoritos Xtream, Usenet e o resto do perfil, por arquivo ou pela rede local com PIN. Chaves, sessões e links de addons, listas e serviços ficam de fora por padrão | Todos, menos o Roku |
| Menus Lateral, Superior e Oculto por perfil | Android TV, LG, Samsung, Windows e Linux |
| Temas Grafite, Azul e Verde, movimento reduzido e Tamanho da interface (Padrão, Médio e Grande, este na Android TV e na Samsung) | Android TV, LG, Samsung, Windows e Linux |
| Opção de ocultar a aba Addons do menu | Todos, menos o Roku |
| Fileiras visíveis na Início, 1, 2 ou 3 de uma vez | LG e Samsung |
| Aviso de versão nova, com a escolha de deixar para depois. No Roku só avisa, e na LG e na Samsung mostra o QR code para reinstalar pelo mesmo método da instalação | Todos |
| Atualização pelo próprio app, que baixa e instala a versão nova | Android, Windows e Linux |
| Medidor de quadros em Configurações, Diagnóstico | Android |
| Discord Rich Presence, desligado por padrão | Windows e Linux |

</details>

<details>
<summary><b>O que o Roku não tem</b></summary>

O Roku não roda JavaScript nem motor de torrent. Ficam de fora o P2P sem debrid, os plugins, o trailer do YouTube, o som de outra fonte, a sincronia de legenda, os downloads e o Chromecast. Para torrent use um addon com debrid.

Também não existem no Roku as fileiras Novos episódios e de trailers, a Minha Início, a Descobrir com catálogos de addon, as Coleções, a loja e o QR code de configuração de addon, marcar como assistido nos cartões, pular abertura, legenda forçada automática, o guia XMLTV, os favoritos e a busca de canal, o backup JSON, o PIN dos pais, as contas Nuvio e Stremio, a importação de perfis da Nuvio, o histórico sincronizado, MDBList, Simkl, PublicMetaDB e Trakt (só o WeTrakr), as boas-vindas, ocultar a aba Addons, os menus Lateral, Superior e Oculto e o movimento reduzido.

</details>

## Versões compatíveis

Todos os arquivos ficam na página de **[Releases](../../releases)**. Não precisa compilar nada.
O Android, a LG, a Samsung e o Windows estão na [release v1.0.39](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39). O Linux, o Roku e o app nativo da Samsung têm cada um a sua release, a [linux-v0.2.11](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.11), a [roku-v1.0.16](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.16) e a [tizen-nativo-v0.1.1](https://github.com/LucasR0cha/JOTV-Android/releases/tag/tizen-nativo-v0.1.1). Os três têm numeração própria.

| Aparelho | Arquivo | Versão atual | Sistema mínimo |
|---|---|---|---|
| Celular ou tablet Android | `JOTV-v1.0.39.apk` | 1.0.39 | Android 6 ou mais novo |
| Android TV, Google TV e TV box | `JOTV-v1.0.39.apk` | 1.0.39 | Android TV 6 ou mais novo (APK para ARM e ARM64) |
| TV LG | `JOTV-webOS-v1.5.56.ipk` | 1.5.56 | webOS 4 ou mais novo, em modo desenvolvedor |
| TV Samsung | `JOTV-Tizen-v1.3.42.wgt` | 1.3.42 | Tizen 3.0 ou mais novo (TVs de 2017 em diante), em modo desenvolvedor. De 2017 a 2019 abre no modo Tizen Legacy, sem Plugins e P2P |
| TV Samsung, app nativo | `JOTV-TizenNativo-v0.1.1.tpk` | 0.1.1 | Tizen 4.0 ou mais novo (TVs de 2018 em diante), em modo desenvolvedor. Convive com o `.wgt` na mesma TV |
| Windows | `JOTV-Windows-v0.2.31-setup.exe` | 0.2.31 | Windows 10 ou 11 de 64 bits |
| Linux Intel ou AMD de 64 bits | `JOTV-Linux-v0.2.11-x86_64-setup.run` | 0.2.11 | Desktop com X11 ou XWayland. Player e bibliotecas incluídos |
| Linux ARM64 ou AArch64 | `JOTV-Linux-v0.2.11-aarch64-setup.run` | 0.2.11 | Desktop com X11 ou XWayland. Player e bibliotecas incluídos |
| Linux Debian ou Ubuntu compatível | `JOTV-Linux-v0.2.11-amd64.deb` ou `JOTV-Linux-v0.2.11-arm64.deb` | 0.2.11 | Bibliotecas da distribuição e X11 ou XWayland |
| TV ou aparelho Roku | `JOTV-Roku-v1.0.16.zip` | 1.0.16 | Roku OS 9.4 ou mais novo, com o modo desenvolvedor ligado |

## Instalação

Escolha o seu aparelho e siga os passos.

<details>
<summary><b>Celular ou tablet Android</b></summary>

1. Baixe o `.apk` da Release direto no aparelho.
2. Abra o arquivo. Na primeira vez o Android pede para liberar a instalação de fonte desconhecida no app que você usou para baixar (navegador ou Arquivos). Libere e confirme.

O APK é para aparelhos ARM, que são quase todos os celulares, tablets e TV boxes. Emulador de computador (MuMu, MEmu, BlueStacks) roda pela tradução do próprio emulador.

</details>

<details>
<summary><b>Android TV e Google TV (qualquer marca)</b></summary>

Vale para Sony, TCL, Philips, Hisense, Xiaomi, NVIDIA Shield, Chromecast com Google TV, Fire TV e
qualquer aparelho com Android TV. A instalação é por sideload, de um destes jeitos.

**Pelo computador, com ADB.** Na TV, libere as opções do desenvolvedor (em geral tocando várias vezes
na versão do sistema em Configurações, Sobre) e ligue a depuração de rede. No PC, com o
[Android Platform Tools](https://developer.android.com/tools/releases/platform-tools) instalado,

```sh
adb connect <ip-da-tv>:5555
adb install JOTV-v<versão>.apk
```

**Direto na TV.** Instale um app como o Downloader ou o Send Files to TV pela loja da própria TV,
baixe o `.apk` por ele e instale.

</details>

<details>
<summary><b>TV LG (webOS)</b></summary>

1. Na TV, instale o app **Developer Mode** pela LG Content Store, entre com uma conta grátis de [developer.lge.com](https://developer.lge.com) e ligue o modo desenvolvedor e o Key Server. Anote o IP e a frase (passphrase) que aparecem na tela.
2. No computador, instale a [CLI do webOS TV](https://webostv.developer.lge.com/develop/tools/cli-installation) (precisa do Node.js) e cadastre a TV uma vez.
   ```sh
   npm install -g @webos-tools/cli
   ares-setup-device
   ```
3. Instale e abra o app.
   ```sh
   ares-install --device <nome-da-tv> JOTV-webOS-v<versão>.ipk
   ares-launch --device <nome-da-tv> com.joabtv.app
   ```

O modo desenvolvedor desliga sozinho depois de alguns dias. Se o app sumir, abra o Developer Mode e
renove a sessão (o IP e a frase podem mudar).

</details>

<details>
<summary><b>TV Samsung (Tizen)</b></summary>

O `.wgt` da release sai assinado com um certificado de desenvolvedor do Tizen. No emulador de TV Samsung (Tizen 10)
esse arquivo foi recusado com o erro `Check certificate error` e só instalou depois de reassinado com um certificado
Samsung que conhece a TV. Também ali o `sdb install` não mostrou o motivo da falha, e quem instalou foi o `tizen install`.
Se a sua TV já aceita o arquivo como veio, pule os passos 4 a 6 e instale direto pelo passo 7. Se aparecer
`Check certificate error`, faça o caminho completo.

1. Na TV, abra a área de Apps, digite **1 2 3 4 5** no controle e ligue o modo desenvolvedor com o IP do seu computador. Reinicie a TV.
2. No computador, instale o [Tizen Studio](https://samsungtizenos.com/tools-download/) (o instalador de linha de comando basta, mas o Certificate Manager precisa da interface). Ele traz o `sdb` e o `tizen`.
3. Conecte à TV.
   ```sh
   sdb connect <ip-da-tv>:26101
   ```
4. Veja o **DUID** da TV, o identificador que o certificado precisa conter. No Device Manager do Tizen Studio ele aparece ao lado da TV, ou pelo terminal.
   ```sh
   sdb shell 0 getduid
   ```
5. Crie o certificado Samsung. No Tizen Studio, abra o **Certificate Manager**, instale a extensão **Samsung Certificate Extension** se ela ainda não estiver, crie um perfil de certificado, escolha **Samsung**, o tipo **TV**, entre com a sua conta Samsung e informe o DUID da TV do passo 4. Guarde o nome do perfil criado.
6. Reassine o arquivo baixado com esse perfil.
   ```sh
   tizen package -t wgt -s <perfil> -- JOTV-Tizen-v<versão>.wgt
   ```
7. Instale na TV. O `<nome-da-tv>` é o nome que aparece na lista do `sdb devices`.
   ```sh
   tizen install -n JOTV-Tizen-v<versão>.wgt -t <nome-da-tv>
   ```
8. Abra o JOTV pela área de Apps da TV.

A cada versão nova, baixe o `.wgt` novo e repita só os passos 6 e 7 com o mesmo perfil, sem desinstalar.

Cada pessoa usa o próprio certificado, com a própria conta Samsung e o DUID da própria TV. O certificado só vale para as TVs cujo DUID foi incluído nele.
Trocar de certificado depois obriga a **desinstalar o app antes** de instalar com o novo, e isso apaga os dados do JOTV na TV. Faça o backup em Configurações antes de trocar.
O arquivo não serve para a loja da Samsung.

O mesmo arquivo serve para qualquer TV com Tizen 3.0 ou mais nova. Em TVs de 2017 a 2019 (Tizen 3.0, 4.0 e 5.0)
ele abre no modo **Tizen Legacy**, sem Plugins e sem P2P. Em TVs de 2020 em diante abre no modo completo.
A TV de 2016 (Tizen 2.4) não é atendida.

**App nativo (`.tpk`)**

O [JOTV Nativo](https://github.com/LucasR0cha/JOTV-Android/releases/tag/tizen-nativo-v0.1.1) é outro app, para TVs de 2018 em diante, e não troca o `.wgt`.

- **TV de 2018 a 2022.** Use o [TizenBrew Installer](https://github.com/reisxd/TizenBrewInstaller/releases) 1.1.3 ou mais novo e escolha o arquivo `.tpk`, ou siga os passos 1 a 3 acima e rode `sdb install JOTV-TizenNativo-v<versão>.tpk`.
- **TV de 2023 em diante (Tizen 7).** Ela pede um pacote assinado com a sua conta Samsung. O TizenBrew Installer cuida disso. Pelo Tizen Studio são os mesmos passos de cima, com o arquivo `.tpk` e `-t tpk` no lugar de `-t wgt`.

</details>

<details>
<summary><b>Windows</b></summary>

1. Baixe o `JOTV-Windows-v<versão>-setup.exe` da [release v1.0.39](https://github.com/LucasR0cha/JOTV-Android/releases/tag/v1.0.39) e abra.
2. O instalador não tem assinatura digital paga, então o Windows pode avisar que protegeu o computador. Clique em **Mais informações** e depois em **Executar assim mesmo**.
3. O JOTV abre em tela cheia. F11 ou Alt+Enter alternam a tela cheia, e o mouse no topo da tela mostra os botões de sair da tela cheia, minimizar e fechar.

</details>

<details>
<summary><b>Linux</b></summary>

Na [release Linux 0.2.11](https://github.com/LucasR0cha/JOTV-Android/releases/tag/linux-v0.2.11), escolha o instalador completo do processador.

- [Intel ou AMD de 64 bits](https://github.com/LucasR0cha/JOTV-Android/releases/download/linux-v0.2.11/JOTV-Linux-v0.2.11-x86_64-setup.run)
- [ARM64 ou AArch64](https://github.com/LucasR0cha/JOTV-Android/releases/download/linux-v0.2.11/JOTV-Linux-v0.2.11-aarch64-setup.run)

1. Feche o JOTV. Nas propriedades do arquivo, habilite a permissão de execução.
2. Abra o instalador e escolha **Instalar e abrir**. A instalação vale para a conta atual e dispensa senha de administrador.
3. Nas próximas vezes, use **JOTV** no menu de aplicativos.

Se o arquivo abrir como texto, execute na pasta do download. Esse comando dispensa marcar a permissão de execução.

```sh
sh ./JOTV-Linux-v0.2.11-x86_64-setup.run
```

No ARM64, troque pelo nome do arquivo AArch64. Player, codecs, fontes, WebKitGTK e bibliotecas já vêm no pacote.
Não é necessário FUSE nem instalar manualmente as dependências do aplicativo. É necessário X11 ou XWayland.

Quem usa AppImage deve executar o novo instalador uma vez. Perfis e configurações são preservados.
O menu do atalho oferece **Desinstalar JOTV**, mantendo os dados da conta. Faça um backup nas Configurações antes de trocar de aparelho.

Os pacotes [amd64.deb](https://github.com/LucasR0cha/JOTV-Android/releases/download/linux-v0.2.11/JOTV-Linux-v0.2.11-amd64.deb)
e [arm64.deb](https://github.com/LucasR0cha/JOTV-Android/releases/download/linux-v0.2.11/JOTV-Linux-v0.2.11-arm64.deb)
também estão disponíveis para Debian, Ubuntu e compatíveis. Eles usam as bibliotecas da distribuição.
As versões Linux têm numeração independente das outras plataformas.

</details>

<details>
<summary><b>Roku</b></summary>

1. Na TV, ligue o modo desenvolvedor. Aperte no controle Início três vezes, Cima duas, Direita, Esquerda, Direita, Esquerda, Direita. Anote o endereço IP, crie uma senha e confirme.
2. Baixe o `JOTV-Roku-v1.0.16.zip` da [release do Roku](https://github.com/LucasR0cha/JOTV-Android/releases/tag/roku-v1.0.16).
3. Abra `http://` seguido do IP da TV no navegador do computador, entre com o usuário `rokudev` e a senha criada, escolha o zip e instale.

O canal fica na lista de aplicativos como JOTV. O modo desenvolvedor mantém o canal até a TV ser reiniciada com a opção desligada.

</details>

<details>
<summary><b>Apple TV ou outra TV sem Android, webOS, Tizen ou Roku</b></summary>

Essas não têm versão própria. Ligue um aparelho com Android TV na entrada HDMI (um Chromecast com
Google TV, um TV Box Android ou um Fire TV Stick) e instale o APK nele. A TV vira só a tela.

</details>

## Para desenvolvedores

Este repositório traz o código do app Android (celular, tablet e Android TV). As versões de LG,
Samsung, Windows e Linux saem como pacote pronto nas Releases.

<details>
<summary><b>Como o app é feito</b></summary>

```
UI (Jetpack Compose)  →  ViewModel (Hilt)  →  Repository  →  Room / Retrofit (TMDB) / addons Stremio (OkHttp)
```

- Jetpack Compose com Material 3 e `androidx.tv` para a TV. Uma árvore só de telas se adapta ao celular, ao tablet e à TV.
- Hilt para injeção de dependência e Room para perfis, Minha Lista, histórico, episódios vistos e downloads.
- Preferências por perfil em `PlatformPrefs`, inclusive a Início personalizada e as coleções.
- Media3 (ExoPlayer) com `MediaSession` e Chromecast, e libtorrent4j no motor P2P.
- Retrofit e OkHttp para o TMDB, com DNS seguro para os links de vídeo dos addons.
- O motor de plugins roda num WebView interno com Workers e QuickJS, sem acesso ao app. O código fica em `data/plugins` e as bibliotecas em `assets/plugins`.

</details>

<details>
<summary><b>Como compilar</b></summary>

Precisa do **JDK 17** (ou do JBR do Android Studio) e do Android SDK. Crie um `local.properties` na
raiz, que não entra no Git,

```properties
sdk.dir=/caminho/para/o/Android/Sdk
```

A chave do TMDB pode ir no `~/.gradle/gradle.properties` como `TMDB_API_KEY`. Depois,

```sh
./gradlew installDebug          # instala num aparelho conectado
./gradlew assembleRelease       # APK de release em app/build/outputs/apk/release/
./gradlew testDebugUnitTest     # testes
```

O APK de release leva só ARM. Para testar num emulador x86, use o `installDebug`, que leva também as
bibliotecas x86.

Sem a `TMDB_API_KEY` o app abre pedindo a sua chave do TMDB em Configurações. O APK das Releases já
vem com uma chave pronta. A sincronia com o
Trakt liga quando `TRAKT_CLIENT_ID` e `TRAKT_CLIENT_SECRET` estão no `local.properties`. Chave do
TMDB em [themoviedb.org/settings/api](https://www.themoviedb.org/settings/api) e app do Trakt em
[trakt.tv/oauth/applications](https://trakt.tv/oauth/applications).

</details>

<details>
<summary><b>Estrutura do projeto</b></summary>

```
app/src/main/java/com/joabtv/app/
├── data/
│   ├── accounts/      contas Stremio e Nuvio e o registro de importação
│   ├── collections/   coleções no formato do Nuvio
│   ├── debrid/        Real-Debrid, TorBox e Premiumize
│   ├── live/          M3U, Xtream e guia XMLTV
│   ├── local/         Room e preferências por perfil
│   ├── plugins/       gerenciador e motor de plugins
│   ├── remote/        TMDB, addons Stremio, legendas e DNS seguro
│   ├── repository/    biblioteca e downloads
│   └── torrent/       motor P2P
├── di/                módulos Hilt
├── domain/model/      filme, série, episódio e elenco
└── ui/
    ├── collections/   coleções, pasta e editor
    ├── common/        componentes e layout adaptável
    ├── live/          TV ao vivo
    ├── movies/        Início, detalhe, busca e player
    ├── navigation/    navegação e menus da TV (lateral, superior e oculto)
    ├── settings/      Seu catálogo, Minha Início, addons, plugins, contas, debrid e perfis
    ├── theme/         cores e tipografia
    └── tv/            telas exclusivas da TV
```

</details>

## Aviso legal

O JOTV não hospeda, não distribui e não guarda vídeo nenhum. Ele é um player e uma interface para
addons de terceiros no protocolo Stremio e para plugins de terceiros, que a própria pessoa escolhe
instalar. O JOTV não traz nem recomenda nenhum plugin. O uso e a legalidade das fontes acessadas por
esses addons e plugins são responsabilidade de quem os instala.

Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB. As capturas usam
dados públicos do TMDB, canais abertos e o filme aberto Sintel, da Blender Foundation (CC BY 3.0),
numa fonte de demonstração.

## Licença

[Apache License 2.0](LICENSE)

O instalador de Windows leva o [mpv](https://mpv.io) como programa separado, que é software livre
sob a GPL. O código do mpv fica em [mpv-player/mpv](https://github.com/mpv-player/mpv) e a build
usada vem de [zhongfly/mpv-winbuild](https://github.com/zhongfly/mpv-winbuild/releases/tag/2026-10-26-baa3e11d42).

O Linux usa a [libmpv](https://github.com/mpv-player/mpv). O pacote Debian depende da biblioteca da
distribuição, e o instalador completo inclui a biblioteca, suas dependências e os arquivos de licença.
O código-fonte do pacote Ubuntu fica na [página do mpv no Launchpad](https://launchpad.net/ubuntu/+source/mpv).

O decodificador de som da LG, da Samsung e do app nativo usa partes do [FFmpeg](https://ffmpeg.org) 7.1.1, sob a GNU LGPL 2.1.
O código e os scripts para refazer essa biblioteca estão na pasta [tools/audiodec](tools/audiodec), e os do app nativo no `JOTV-TizenNativo-v0.1.1-codigo-do-som.zip` da [release dele](https://github.com/LucasR0cha/JOTV-Android/releases/tag/tizen-nativo-v0.1.1).

O app nativo da Samsung abre imagem WebP com um porte da [libwebp](https://chromium.googlesource.com/webm/libwebp) 1.6.0, do Google, sob a licença BSD. O texto dela vai dentro do pacote.

O motor de plugins leva o QuickJS e bibliotecas JavaScript de código aberto. As licenças ficam em
`app/src/main/assets/plugins/LICENSES.txt`.

Para compilar a integração Simkl, configure a propriedade Gradle `SIMKL_CLIENT_ID` com o identificador público do aplicativo.
