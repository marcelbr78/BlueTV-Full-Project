# Histórico do painel

## 1.0.5

- As listagens e os detalhes administrativos não recebem mais usuário, senha nem URL M3U. O editor carrega as credenciais somente quando é aberto para aquele cliente.
- A senha fica mascarada nos formulários e os campos de usuário e senha são apagados ao fechar os modais.
- As respostas administrativas e as rotas de status do APK usam `Cache-Control: no-store`; os formatos de ativação e atualização do APK não mudaram.

## 1.0.4

- A lista de canais em Jogos e Canais ganhou um seletor recolhido para consultar os canais de um servidor Xtream de referência ou de uma conta BlueTV ativa.
- A busca permite marcar vários canais e acrescentar seus nomes sem apagar a lista existente. A publicação continua exigindo o clique em Salvar canais.

## 1.0.3

- A seleção de canais em cada jogo da agenda usa uma lista recolhida com busca pelo nome e permite escolher vários canais sem mostrar todas as opções na tela.
- Os canais já associados ao jogo continuam selecionados ao abrir o editor e podem ser removidos individualmente. O formato de publicação da agenda não mudou.

## 1.0.2

- O painel apresenta os dados de clientes, servidores e mensagens como texto. Os botões recebem seus valores pelo código, sem inserir credenciais em eventos HTML.
- Os logs do backend registram eventos e categorias de erro, sem incluir senhas, telefones ou o conteúdo das mensagens de ativação.

## 1.0.1

- A aba Atualizações Mario TV aceita o APK e o TXT da mesma versão e valida o pacote Android e os dados do manifesto.
- O histórico mantém os arquivos das publicações do Mario TV para download. O painel incorpora a versão que já estava publicada.
- A versão do painel aparece na barra lateral e na rota `/health`.

## 1.0.0

- Ponto de recuperação da implantação anterior. Merge do PR #42, commit `29fd4b193aa997f334e9ec06f6d06f17e464e4a2`.
- Os PRs #38 a #42 registram a seleção de canais do Mario TV, a publicação por cadastro, a seleção de todos os resultados e a compatibilidade com o atualizador antigo.

## Recuperação do painel

Atualize a versão em `package.json` e `package-lock.json` e registre as mudanças neste arquivo junto com o PR. O Render publica a branch `master`. Após verificar a implantação, marque o commit do merge com a tag `painel-v<versão>`. Para voltar à implantação anterior, use o deploy correspondente à tag no Render ou reverta o PR da alteração na `master`. A numeração do APK é independente da versão do painel.
