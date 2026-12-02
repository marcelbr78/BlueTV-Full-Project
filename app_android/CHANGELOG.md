## [1.0.059] - 2026-11-27
- A lista de Jogos ganhou cartões mais informativos inspirados no pôster do dia: campeonato, horário, escudos, confronto e canais aparecem juntos.
- A seleção mantém o uso pelo controle remoto. Ao abrir uma partida, o app continua oferecendo Assistir ou escolher entre os canais encontrados para aquele cliente.
- A interface recebeu contraste roxo e dourado para aproximar o visual do card de referência sem sair do tema escuro do BlueTV.
- Build debug 1.0.059 compilado sem erros. Não foi realizado teste em TV física nesta alteração.

## [1.0.058] - 2026-11-24
- A aba Jogos agora aproveita automaticamente partidas publicadas nas categorias de eventos do provedor quando a agenda do painel está vazia ou indisponível.
- Quando o painel e o provedor têm jogos do dia, o app combina as listas e evita repetir a mesma partida; os canais continuam selecionáveis e usam o catálogo do cliente.
- O painel identifica categorias JOGOS DO DIA pelo nome, mesmo quando o provedor altera os IDs, e mantém os IDs antigos como fallback.

## [1.0.057] - 2026-11-24
- Episódios de cada temporada agora aparecem em ordem numérica, mesmo quando o provedor envia a lista fora de sequência. Empates usam título e ID para manter uma ordem estável.
- O mosaico, a ficha, a seleção de temporada, a reprodução e o cache de catálogo foram mantidos.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.057.apk`.

# Changelog - BlueTV Android

## [1.0.061] - 2026-11-27
- A Classificação ganhou um seletor com os campeonatos cadastrados no painel Jogos e Canais.
- O app carrega a tabela do campeonato escolhido, incluindo pontos, jogos, vitórias, empates, derrotas, saldo e grupos quando existirem.
- Competições de mata-mata sem tabela por pontos informam isso no lugar de mostrar uma classificação incorreta.
- As tabelas externas exibem o crédito e o link da fonte; o Brasileirão Série A mantém a tabela da CBF.
- APK preparado para o usuário conferir no atualizador BlueTV; aguarda validação no aparelho.

## [1.0.060] - 2026-11-27
- No Guia de Jogos, partidas do Brasileirão Série A exibem abaixo de cada time sua posição e pontuação na tabela.
- O cartão usa a mesma classificação do painel; partidas de outros campeonatos e times sem correspondência não exibem dados de tabela.
- Quando o backend informa que a classificação veio de cache antigo, o cartão sinaliza “tabela em cache”.
- APK de teste preparado para validação em TV Box/dispositivo físico; essa versão ainda depende do teste do usuário para confirmar leitura e apresentação no aparelho.

## [1.0.056] - 2026-11-24
- Filmes e Séries abrem as categorias e listas visitadas a partir do cache privado de cada conta, com reaproveitamento das capas salvas em disco.
- Os dados são atualizados em segundo plano após 24 horas da última consulta bem-sucedida. A última cópia continua disponível quando a rede falha. Atualizar catálogo, em Minha conta, antecipa a próxima consulta.
- O app antecipa as capas da linha seguinte e recupera a posição da grade e o título selecionado ao voltar da ficha ou quando o Android recria a tela.
- Testado em Android 6 e Android TV 7. Em catálogo de teste, Filmes e Séries abriram do disco com o servidor desligado. A reabertura com cache recente dispensou consultas ao catálogo de Filmes e downloads das capas já salvas. O teste simulou 25 horas, confirmou a atualização em segundo plano e verificou o foco após recriar a tela.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.056.apk`.

## [1.0.055] - 2026-11-24
- Corrigido o carregamento das capas de Filmes e Séries no mosaico em Android 6 e 7.0. A origem de imagens do TMDB usa um certificado raiz que falta nessas versões do Android. O app inclui esse certificado público para validar a conexão HTTPS das capas do mosaico.
- A 1.0.054 apresentou a falha de certificado em emuladores de Android 6 e 7.0. Na 1.0.055, os 12 cartões de categoria testados em cada emulador exibiram capas do catálogo real, seis em Filmes e seis em Séries. A instalação por cima da 1.0.054 preservou a ativação.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.055.apk`.

## [1.0.054] - 2026-11-24
- Filmes e Séries retomam o mosaico da 1.0.052, com um cartão grande, quatro cartões menores e dois cartões verticais. Mais categorias abre os demais grupos quando eles excedem o espaço da tela.
- Todos e cada categoria carregam o catálogo completo retornado pelo provedor. O controle abre os cartões na aba atual, e Voltar recupera o foco no cartão ou no atalho Mais categorias.
- Comparado com a 1.0.052 em 720p e 1080p. As posições e dimensões dos cartões coincidiram nas duas abas. Em catálogo simulado, foram conferidos as capas, os títulos além dos limites antigos, Mais categorias, a ficha de filme, a lista de episódios e a prévia ao vivo. A instalação sobre a 1.0.053 preservou a ativação.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.054.apk`.

## [1.0.053] - 2026-11-24
- Filmes e Séries abrem em um mosaico rolável. Cada categoria aparece em um cartão com a capa disponível no catálogo. Todos abre o acervo da aba, e as demais categorias abrem pelo respectivo ID do provedor.
- A seleção de um cartão pelo controle abre a grade de títulos na mesma aba. Voltar retorna ao cartão selecionado, inclusive após rolar o mosaico. As setas esquerda e direita continuam alternando as abas a partir do menu superior.
- A grade de títulos exibe todos os itens retornados para a seleção, respeitando o controle parental. A leitura dos títulos ocorre enquanto a resposta chega, e a saída da aba cancela a consulta que ficou para trás.
- Instalação sobre a 1.0.052 verificada com o mesmo ID de ativação em emuladores Android 6 e Android TV 7. Com catálogo simulado, foram conferidas as capas, a abertura de categorias com nomes iguais, itens além dos limites antigos, a volta ao cartão, os filtros, os episódios e a prévia de TV ao vivo.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.053.apk`.

## [1.0.052] - 2026-11-24
- As seis abas do menu superior passam a trocar de seção com as setas do controle, automaticamente ao receberem o foco.
- O foco do controle fica no menu durante a troca de aba. Pressione a seta para baixo para entrar nas categorias, nos canais ou no guia.
- Ao passar rapidamente pelas abas, o app espera uma breve pausa antes de carregar o catálogo da aba selecionada.

## [1.0.051] - 2026-11-24
- TV ao vivo, Filmes, Séries, Kids, Anime e Jogos ficam lado a lado no topo e abrem direto pelo controle remoto.
- O atalho Filtros abre uma grade de resultados no contexto da aba ou da categoria visitada. O seletor permite mudar para outros catálogos.
- Gênero, ano, país, áudio, nota e categoria podem ser combinados quando há dados. Os filtros em uso são destacados e podem ser limpos juntos.
- A seleção de filtros é mantida por catálogo enquanto a janela está aberta. A busca por título continua disponível com teclado direcional.

## [1.0.050] - 2026-11-24
- Tela inicial reorganizada com TV ao vivo, Filmes e Séries em destaque. Kids, Anime e Jogos abrem pelo botão Mais.
- Cabeçalho compacto com o logo do BlueTV, vencimento da assinatura, busca, filtros, Minha conta e relógio.
- Fundo azul-marinho e abas com estados distintos para foco do controle e seção ativa. A lista ao vivo ganhou mais espaço e linhas compactas para exibir melhor os nomes dos canais.

## [1.0.049] - 2026-11-24
- Retorno à base original do BlueTV 1.0.046, com as telas, o player e a grade completa de Minha conta.
- Código de versão 49 para permitir a instalação sobre a 1.0.048 usando o mesmo pacote e certificado.
- APK para Android 6.0 (API 23) ou mais recente.

## [1.0.046] - 2026-11-24
- Minha conta tem um cartão compacto à esquerda com nome, validade da assinatura, ativação e ID do aparelho. O cabeçalho mostra a data e o horário do dispositivo.
- O painel direito tem oito quadrados: Conta, Reprodução, Legendas, Controle parental, Biblioteca, Internet, Manutenção e Suporte. Cada quadrado abre suas próprias opções.
- O controle remoto navega pela grade e pelos submenus. Voltar fecha o submenu e seleciona novamente o quadrado que o abriu.
- Navegação verificada no emulador Android TV em 720p e 1080p com conta de teste. A troca do idioma de áudio salvou a preferência.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.046.apk`.

## [1.0.045] - 2026-11-23
- Busca de filmes e séries no topo da tela inicial, inclusive a partir de TV ao vivo. Pesquisa por título sem distinção de acentos, com acesso ao acervo completo retornado e à categoria aberta.
- Tela de catálogo com teclado para o controle remoto, capas e identificação de filme ou série. Voltar da ficha mantém a consulta, os filtros e o item selecionado.
- Filtros combináveis por tipo de mídia, categoria, gênero, ano, país, idioma de áudio e nota mínima. Cada opção usa os dados presentes no catálogo, respeitando a proteção parental.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.045.apk`.

## [1.0.044] - 2026-11-22
- Corrigida a reprodução após sair da TV ao vivo. Filmes, episódios e arquivos baixados passam a abrir a mídia escolhida mesmo quando havia um canal na fila de reprodução.
- A fila de canais e a seleção automática de sinal seguem disponíveis no player aberto pela TV ao vivo e pela aba Jogos.
- A lupa em Filmes, Séries, Kids e Anime pesquisa por título na aba ou na categoria aberta, como Netflix. A busca encontra títulos além da primeira página do catálogo e aceita nomes digitados sem acentos.
- Verificado em emulador Android TV com catálogo simulado. A mesma sequência após assistir ao Premiere reproduziu o filme na nova versão. Foram testadas a busca na Netflix, a busca sem acentos, a reprodução de episódios em Séries e Anime e a reprodução de filme em Kids.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.044.apk`.

## [1.0.043] - 2026-11-22
- O ícone do BlueTV ganhou fundo azul-marinho e quadrado central azul vivo, com o desenho original. A mesma paleta aparece no ícone em Minha conta.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.043.apk`.

## [1.0.042] - 2026-11-22
- A tela principal e Minha conta mostram o vencimento em dia/mês/ano. Quando a data não vem do painel, o app consulta a validade no servidor do catálogo e guarda a última resposta disponível.
- O mosaico Kids inclui atalhos com títulos reais quando há poucas categorias. A grade ocupa o espaço disponível mesmo em catálogos pequenos e continua excluindo categorias e entradas identificadas como adultas.
- Minha conta traz Speedtest e Controle parental perto do topo. O Speedtest estima download, upload e latência HTTP até a Cloudflare. O controle parental usa o PIN local para gerenciar o bloqueio das categorias adultas.
- Em TV ao vivo, o canal focado ganha o mesmo fundo amarelo das abas. O canal selecionado mantém uma borda amarela discreta enquanto o foco está em outro lugar.
- A prévia de TV ao vivo tem botão Tela cheia mais compacto. O guia EPG aparece abaixo do botão e mostra o programa atual e o próximo conforme os dados do canal.
- Na raiz de cada aba, pressione Voltar uma vez para ver o aviso e mais uma vez em até três segundos para sair. Dentro de listas e telas secundárias, Voltar continua retornando à tela anterior.
- O painel de Jogos agora lista Premiere Clubes e Premiere 2 a 7. Os nomes antigos da lista e da agenda passam a aparecer como Premiere Clubes.
- Build debug e assinatura verificados. Em emulador Android TV API 24, foram testados catálogo e ativação simulados, navegação por controle, PIN parental, saída em dois toques e Speedtest com conexão real. A lista e a agenda do painel foram conferidas em produção.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.042.apk`.

## [1.0.041] - 2026-11-22
- Ao abrir o app, o BlueTV consulta a versão publicada no painel e oferece baixar atualizações. O APK é conferido por SHA-256 antes de abrir o instalador Android; a confirmação final de instalação continua sendo solicitada pelo sistema.
- O painel web passa a aceitar o APK e o TXT da versão, valida os dados e mostra o histórico das melhorias publicadas. O build gera o TXT de melhorias junto ao APK.
- As versões anteriores não consultam o painel. Instale a 1.0.041 uma vez; depois, ela poderá oferecer as novas versões publicadas.
- Arquivos gerados em `app/build/outputs/apk/debug/app-debug-v1.0.041.apk` e `app/build/outputs/apk/debug/BlueTV-1.0.041.txt`.

## [1.0.040] - 2026-11-22
- A reprodução ao vivo passa a iniciar em HD/720p quando essa variante existe; se não existir, começa pela qualidade mais baixa disponível.
- Se o sinal falhar ou permanecer carregando por 10 segundos, o player tenta automaticamente uma variante inferior e depois mantém as tentativas de reconexão na menor qualidade.
- O seletor manual continua disponível para canais com variantes e mostra as qualidades em ordem da mais alta para a mais baixa. A escolha manual também pode reduzir automaticamente se a transmissão falhar.
- Build debug solicitado pelas regras do projeto. Reprodução com a lista real do provedor e TV Box física ainda precisa de validação.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.040.apk`.

## [1.0.039] - 2026-11-22
- Ao entrar em Jogos, o Guia aparece direto, com os confrontos à direita e o menu lateral Todos, Calendário, Classificação, Canais de Jogos e Canais esportivos. Os cartões destacam horários, times, escudos e canais.
- O guia dá destaque ao Brasileirão Série A. Todos apresenta a agenda completa, o calendário permite escolher entre sete datas e Classificação mostra a tabela oficial da Série A.
- O servidor passou a completar a agenda com os confrontos oficiais confirmados e usa os dados estruturados da Série A quando disponíveis. As partidas que já foram editadas no painel são preservadas. Confirmados os três confrontos de 22/11, a consulta de data futura e a classificação de 20 clubes em produção.
- Testado no emulador com a agenda de produção e um catálogo simulado. Verificados os três jogos, escolha de sinal dedicado, calendário, classificação, menu lateral pelo controle e Canais de Jogos. Build e assinatura do APK verificados.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.039.apk`.

## [1.0.038] - 2026-11-22
- A aba Jogos ganha Canais de Jogos, uma lista separada da agenda e das categorias esportivas. A lista usa a ordem salva no painel web, filtra os canais disponíveis para cada assinante e agrupa variantes de qualidade.
- A lista é consultada ao abrir o cartão. O painel Jogos e Canais permite cadastrar vários nomes, um por linha, e usa a mesma configuração no editor da agenda.
- O endpoint protegido e o painel atualizado foram verificados em produção após a publicação da PR 3. O build e a assinatura do APK foram verificados. No emulador, o painel publicado e um catálogo simulado produziram sete canais na ordem configurada. Foram verificados a seleção, a reprodução e o retorno à aba Jogos.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.038.apk`.

## [1.0.037] - 2026-11-22
- Jogos cruza os canais da agenda com os do catálogo por nome normalizado e mantém a numeração de emissoras como ESPN, ESPN 2 e ESPN 3. Variantes de qualidade entram na mesma opção. Sinais dedicados exigem correspondência dos dois times e do horário.
- Os cartões mostram competição, horário, times, canais e, quando publicados na agenda, placar e escudos. Ao selecionar um cartão, um sinal abre direto, vários sinais abrem o seletor e a ausência de sinal mostra os canais informados pela agenda.
- Build e assinatura verificados. Os testes do cruzamento cobriram aliases, variantes, numeração, sinais dedicados e divisões de times. No emulador, a agenda real e um catálogo simulado validaram abertura direta, escolha entre três fontes e ausência de correspondência para um canal genérico. O catálogo real da TV Box ficou fora do teste.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.037.apk`.

## [1.0.036] - 2026-11-22
- Minha conta agora tem cartão fixo de assinatura e seções de conta, biblioteca, reprodução, manutenção e suporte, com navegação e rolagem pelo controle.
- Minha biblioteca tem Favoritos, Histórico, Continuar assistindo e Downloads. Os favoritos antigos são recuperados conforme o catálogo é aberto. A reprodução registra filmes, canais e episódios, e o progresso é mantido por conta.
- Filmes podem ser baixados nos detalhes. Episódios podem ser baixados ao segurar OK. A tela Downloads acompanha o estado, abre o arquivo offline e permite remover ou cancelar a transferência.
- Reprodução oferece 4:3 e 16:9. Manutenção ganhou limpeza de histórico, separada da limpeza dos pontos de retomada.
- Ajuda e feedback usam o contato do BlueTV. Solicitar renovação exibe um QR Code do atendimento. Sair da conta remove o acesso local e aguarda o usuário escolher Entrar novamente.
- Build e assinatura verificados. No emulador Android TV API 24 foram testados o favorito novo e o antigo, histórico, retomada, download e reprodução com o acesso ao catálogo local cortado, QR de renovação, histórico de episódio, formato 4:3, ajuda e estado desconectado ao reiniciar. O teste usou conta simulada e vídeos locais.
- Fluxos com pagamento dentro do app, pedidos, cupons, vinculação de e-mail e telefone e atualizações distribuídas dependem de integrações próprias do BlueTV.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.036.apk`.

## [1.0.035] - 2026-11-22
- Minha conta reúne Reprodução global, Controle parental e Manutenção ao lado dos dados da conta e da assinatura.
- Formato de tela preserva a configuração anterior. A prévia e o player em tela cheia usam o idioma preferido do áudio, idioma e ativação das legendas, tamanho e cor escolhidos.
- Controle parental com PIN permite cadastrar, alterar ou desativar o bloqueio das categorias identificadas como adultas. A lista Todos e os canais associados aos jogos usam as categorias informadas pelo fornecedor.
- Manutenção oferece recarregar catálogo, limpar cache de imagens e limpar pontos de retomada de filmes e episódios com confirmação.
- Build e assinatura verificados. No emulador Android TV API 24 foram testados o menu, a gravação das preferências, a ocultação de categoria e canal marcados como adultos, a rejeição do PIN incorreto, a atualização do catálogo e a limpeza do progresso. A seleção de faixas e a aparência das legendas ainda precisam ser verificadas com mídia real.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.035.apk`.

## [1.0.034] - 2026-11-22
- Mosaicos de Filmes, Séries, Kids e Anime mostram capas fornecidas pelo catálogo, com o nome da categoria sobre a imagem. As consultas das capas são canceladas ao sair da vitrine.
- Jogos consulta a agenda antes de buscar canais. Agenda vazia ou indisponível mostra uma mensagem e um atalho para os grupos esportivos do catálogo. O mesmo atalho aparece no mosaico de Jogos.
- As rotas de hoje e amanhã responderam HTTP 200 com listas vazias no backend. A origem da ausência da programação permanece em aberto.
- Build e assinatura verificados. No emulador, uma imagem local apareceu no mosaico, o backend real respondeu com agenda vazia e o atalho exibiu um canal esportivo do catálogo simulado.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.034.apk`.

## [1.0.033] - 2026-11-22
- Filmes, Séries, Kids e Anime abrem com mosaicos de cartões de categoria. O catálogo só aparece ao selecionar um cartão. Voltar retorna ao cartão selecionado e Mais categorias mostra os grupos extras.
- Match agora aparece como Jogos, com cartões de Jogos de hoje e Calendário. A agenda consulta as rotas de hoje e amanhã do backend e abre os canais associados quando disponíveis.
- Build e assinatura verificados. No emulador Android TV API 24 foram testados os mosaicos, a navegação pelo controle, os grupos adicionais, a abertura de conteúdo, o retorno aos cartões e o seletor do calendário. O teste usou catálogo local. A agenda real de Jogos ficou fora do teste.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.033.apk`.

## [1.0.032] - 2026-11-22
- Kids e Anime ficam disponíveis ao lado de TV ao vivo, Filmes e Séries. A abertura após a ativação leva a TV ao vivo com lista de canais, prévia e programação.
- As abas temáticas usam os grupos de filmes e séries do catálogo. Os grupos são identificados por palavras no nome, categorias marcadas como adultas são excluídas e cada item abre no fluxo de filme ou série correspondente.
- Build debug e assinatura verificados. No emulador Android TV API 24, foram testados início em TV ao vivo, navegação por controle em Kids, grupos de filmes e séries em ambas as abas, detalhes de série e retorno a TV ao vivo, com catálogo local simulado.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.032.apk`.

## [1.0.031] - 2026-11-22
- Minha conta tem um cartão com usuário, situação da ativação, validade e ID do aparelho, ao lado dos atalhos de conta e ajustes. A seta para cima em qualquer aba do catálogo leva ao botão Minha conta.
- Dados de conexão passam a usar as preferências da ativação atual, com leitura das chaves antigas quando necessário. A senha fica mascarada e reativação pede confirmação.
- Formato da tela (Original, Zoom ou Preencher) compartilha a preferência existente do player. Adicionados limpeza do cache de imagens e tela de versão.
- Build debug e assinatura verificados. No emulador Android TV API 24 foram testados acesso pelo controle, dados simulados, gravação do formato, ação de limpeza, abertura da confirmação de reativação e retorno ao catálogo.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.031.apk`.

## [1.0.030] - 2026-11-22
- A tela inicial após ativação abre em TV ao vivo, com abas no topo, lista e filtro de canais à esquerda, prévia e programação à direita e acesso a Minha conta.
- Pressionar OK em um canal carrega a prévia. O botão Tela cheia abre o player existente e libera a prévia para evitar duas conexões simultâneas. Voltar retorna ao canal selecionado.
- Build e assinatura verificados. No emulador Android TV API 24 foram validados o filtro de categorias, reprodução da prévia local, programação, navegação para tela cheia e retorno. O teste usou ativação simulada.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.030.apk`.

## [1.0.029] - 2026-11-22
- BlueTV abre um painel próprio após a ativação, com atalhos para TV ao vivo, filmes, séries e Minha conta.
- O painel mostra a validade da assinatura e usa foco azul para o controle remoto. O botão Início ou Voltar leva do catálogo ao painel.
- O catálogo é carregado ao entrar em uma seção. Respostas pendentes são descartadas ao voltar para o painel ou mudar de seção.
- Build debug e assinatura verificados. No emulador Android TV API 24, as teclas direcionais abriram TV ao vivo, filmes, séries e Minha conta, com retorno ao painel. O teste usou ativação simulada e catálogo local.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.029.apk`.

## [1.0.028] - 2026-11-22
- O contador de reconexões automáticas só zera após 15 segundos de reprodução contínua. Se o stream alternar rapidamente entre pronto e falha, o BlueTV esgota as tentativas e oferece o botão Reconectar.
- A comparação estática com o Infinity TV - Teste identificou Media3 e monitoramento da reprodução para recuperação de falhas. O BlueTV segue com minSdk 23.
- Build debug concluído. O manifesto e a assinatura do APK foram verificados. Falta testar as reconexões em uma TV Box.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.028.apk`.

## [1.0.027] - 2026-11-19
### Catálogo e Android TV
- Match, Kids, Anime e Esportes aparecem cinza e com o rótulo Em desenvolvimento. As abas ficam desabilitadas para toque e controle remoto.
- Grupos Adultos, XXX e +18 ficam no fim da lista, na ordem do catálogo. Os demais continuam em ordem alfabética.
- A lista principal, os episódios e os controles do player ganharam margens para TVs que recortam as bordas do sinal HDMI. O vídeo abre em Original por padrão.

### Player em tela cheia
- Menu ou Info do controle abre opções de canais, qualidade e formato da tela, com navegação pelas setas e confirmação com OK.
- Qualidade usa variantes do canal quando fornecidas e faixas de vídeo quando estão presentes no stream. Formato permite Original, Zoom e Preencher e guarda a escolha.
- Controle de reprodução tem pausa e, para vídeos, barra de progresso e saltos de 10 e 30 segundos. Áudio e legendas aparecem conforme as faixas da mídia. Falhas repetidas oferecem Reconectar.
- Build debug aprovado com minSdk 23. No emulador Android TV API 24, foram validados as abas desabilitadas, a ordem das categorias, a seleção SD pelo controle, Zoom e a troca de canal com catálogo local. Falta verificar o recorte da TV na box Android 6.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.027.apk`.

## [1.0.026] - 2026-11-19
### Integração com o painel
- Ativação, consulta de clientes e heartbeat usam o backend do painel BlueTV no Render.
- Chave do app configurada no build via `BLUETV_APP_API_KEY` ou pelo arquivo privado `render-app-api-key.txt` na pasta BlueTV.
- Build debug aprovado. O APK gerado contém o endereço e a chave validados na API, que retornou HTTP 200 e status pendente para um código fictício.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.026.apk`.

## [1.0.025] - 2026-11-19
### TV e reprodução
- A tela principal abre em TV ao vivo. Selecionar um canal abre o player em tela cheia em uma etapa, sem iniciar uma prévia em paralelo.
- O player usa a mídia passada pela tela de origem. A troca de canais fica restrita à TV ao vivo, e a retomada de filmes usa a posição salva na abertura da mídia.
- Séries abrem explicitamente a lista de episódios. Filmes e séries consultam o catálogo usando as mesmas preferências de credenciais da tela principal, com fallback para as chaves antigas.
- O catálogo mostra estados vazio ou indisponível e ignora respostas de uma aba ou categoria que perdeu a seleção.

### Referência e validação
- Inspeção estática do Infinity TV 1.3.3 com AAPT e dexdump identificou entrada Android TV, tratamento de teclas e componentes ExoPlayer com HLS.
- Build debug aprovado. No emulador Android TV API 24, um catálogo simulado confirmou a abertura do player e requisições distintas para canal, filme e episódio. O backend de produção e transmissões reais ficaram fora desse teste.
- APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.025.apk`.

## [1.0.024] - 2026-11-19
### Validação de Build e Teste na TV Virtual:
- **Build Bem-Sucedido:** Compilação concluída sem erros via `./gradlew app:assembleDebug`.
- **APK Gerado:** `app/build/outputs/apk/debug/app-debug-v1.0.024.apk`.
- **Análise do Emulador TV:** Verificado que o ambiente headless/sandbox atual do container não suporta a aceleração gráfica do AVD (`Television_1080p`), resultando em restrição de hardware virtual (SIGSEGV no driver gráfico do emulador).

### Tela de Ativação / Primeiro Acesso:
- **Botão "Ativar Depois (Pular)":** Adicionado botão na tela inicial de ativação (`ActivationActivity`) para permitir que o usuário pule o escaneamento do QR Code e acesse o aplicativo diretamente.
- **Persistência de Status (Skipped):** Armazenamento do status de ativação como `skipped` no SharedPreferences, garantindo navegação direta para a `HomeActivity` nos próximos acessos.

## [1.0.023] - 2026-11-19
### Correção de Build e Configuração de Ambiente:
- **minSdk alterado para 23 (Android 6.0):** App agora tem suporte mínimo a Android 6.0 Marshmallow (API 23), conforme solicitado.
- **Gradle atualizado para 8.14:** Necessário para compatibilidade com AGP 8.13.2 (mínimo Gradle 8.13).
- **OpenJDK 21 instalado:** Resolvido conflito de JVM — JBR embutido (Java 25) era incompatível com Gradle 8.x. Java 21 LTS instalado via apt e configurado como JAVA_HOME do build.
- **Build confirmado sem erros:** APK gerado em `app/build/outputs/apk/debug/app-debug-v1.0.023.apk`.

## [1.0.017] - 2024-05-24
### Match Center - Engenharia de Deep Scan:
- **Deep Scan de EPG:** Implementada varredura profunda que consulta o EPG individual de cada canal de esportes para encontrar jogos.
- **Detecção de Confrontos:** Algoritmo aprimorado para identificar "Time A x Time B" mesmo quando a informação não vem na lista principal.
- **Agrupamento Multicanal:** Jogos encontrados em múltiplos canais (ex: ESPN e TNT) são unificados em um único card de evento.
- **Seleção de Transmissão:** Ao clicar no jogo, o usuário escolhe por qual canal deseja assistir.

## [1.0.016] - 2024-05-24
### Match Center - Otimização de Futebol:
- **Priorização de Futebol:** Ajustada a lógica da aba MATCH para focar inicialmente em jogos de futebol.
- **Engenharia de EPG:** Melhorada a detecção de confrontos varrendo todos os canais de esporte.
- **Status "Em Breve":** Categorias não-mapeadas marcadas como futuras transmissões.

## [1.0.014] - 2024-05-24
### Estabilidade e Consolidação:
- **Backup de Segurança:** Versão consolidada e validada na TV como ponto de restauração estável.
