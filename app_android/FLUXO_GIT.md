# Fluxo de desenvolvimento do BlueTV Android

1. Criar um ramo a partir do `master` atualizado. Alterar somente os arquivos da tarefa.
2. Atualizar `app/build.gradle` e `CHANGELOG.md` quando houver uma nova versão do app.
3. Compilar com `APP_API_KEY` fornecida pelo ambiente ou pelo arquivo local indicado em `app/build.gradle`. Não colocar a chave no Git.
4. Conferir o diff e abrir um pull request. Integrar ao `master` após revisar e testar.
5. Quando a versão estiver pronta e testada, publicar APK e TXT na aba BlueTV do painel. Conferir versão e hash no atualizador e testar na TV Box.

Arquivos de build, configurações locais do Android Studio, chaves e APKs gerados ficam fora dos novos commits. O `master` também serve o painel no Render; enviar um ramo ao GitHub não publica o app nem altera o painel em produção.
