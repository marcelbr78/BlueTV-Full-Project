# Backend IPTV - Integração BlueTV

Este projeto é um backend em Node.js projetado para gerenciar a automação de testes de IPTV para o aplicativo Android, integrando-se com a Evolution API (WhatsApp), BotBot e Painel IPTV.

## 📋 Visão Geral do Projeto

O sistema automatiza a entrega de contas de teste via WhatsApp.
1. O **Cliente** escaneia um QRCode (no App/TV).
2. O **BotBot** inicia o atendimento e solicita a conta ao **Painel IPTV**.
3. O **BotBot** devolve um link de ativação para o cliente.
4. O **Cliente** clica e envia o comando `ATIVAR_TESTE` via WhatsApp.
5. O **Backend** processa, salva e libera o acesso no App.

## 🔄 Fluxo Completo de Ativação

Abaixo está o diagrama detalhando a interação completa, desde o QR Code:

```mermaid
sequenceDiagram
    participant C as Cliente
    participant B as BotBot
    participant P as Painel IPTV
    participant E as Evolution API
    participant BK as Backend (Node.js)
    participant APP as App Android

    Note over C,P: Fase 1: Início e Geração
    C->>B: 1. Escaneia QR Code / Inicia Chat
    B->>P: 2. Solicita Credenciais (API)
    P->>B: 3. Retorna Login/Senha
    B->>C: 4. Envia Link ATIVAR_TESTE<br/>(wa.me/...text=ATIVAR_TESTE...)

    Note over C,BK: Fase 2: Ativação
    C->>E: 5. Envia msg "ATIVAR_TESTE user pass"
    E->>BK: 6. Webhook (POST /webhook/evolution)
    BK->>BK: 7. Processa e salva (SQLite)

    Note over APP,BK: Fase 3: Login
    APP->>BK: 8. Polling (/app/status)
    BK->>APP: 9. Retorna Credenciais
    APP->>APP: 10. Login Realizado
```

## 🛠️ Arquitetura

- **Backend**: Node.js com Express
- **Banco de Dados**: SQLite3
- **Integração Externa**: Evolution API
- **Automação de Chat**: BotBot
- **Gestão de Contas**: Painel IPTV

## 🚀 Instalação e Configuração

### Pré-requisitos
- Node.js (v18 ou superior)
- Docker (para executar a Evolution API)

### Passos para Instalação

1. **Clone o repositório**:
   ```bash
   git clone <seu-repositorio>
   cd backend-iptv
   ```

2. **Instale as dependências**:
   ```bash
   npm install
   ```

3. **Inicie o Servidor**:
   ```bash
   npm start
   ```

## 🔌 API Endpoints Principais

### Webhook Evolution
- `POST /webhook/evolution`: Recebe o comando `ATIVAR_TESTE` enviado pelo cliente.

### Autenticação dos webhooks

Os handlers de Evolution e BotBot exigem um segredo de pelo menos 32 bytes no cabeçalho `X-Webhook-Secret` (ou `Authorization: Bearer ...`). Configure os segredos somente no ambiente do servidor e na integração que envia cada evento; nunca os grave no repositório. O backend usa `EVOLUTION_WEBHOOK_SECRET` para `/webhook/evolution` e `BOTBOT_WEBHOOK_SECRET` para `/webhook/botbot` e `/webhook/whatsapp`.

**Migração obrigatória antes de publicar esta proteção:** configure e valide os cabeçalhos nas integrações primeiro. O `docker-compose.yml` atual usa a URL global da Evolution sem cabeçalho customizado, e o suporte da versão Evolution instalada precisa ser confirmado antes de trocar esse modo. Também confirme que o BotBot permite cabeçalho customizado. Sem os segredos, os handlers respondem `503`; com segredo configurado e cabeçalho ausente/incorreto, respondem `401`. Não publique esta alteração até ambos os emissores legítimos estarem preparados.

### Aba Evolution no painel administrativo

Configure no backend BlueTV as variáveis `EVOLUTION_API_URL` (endereço HTTPS da API), `EVOLUTION_API_KEY` (chave do serviço Evolution) e, opcionalmente, `EVOLUTION_INSTANCE` (nome da instância que o painel deve exibir).

Abra **Evolution** no menu do painel para consultar a instância existente e parear por QR Code ou por número de telefone. A confirmação é feita no WhatsApp do celular.

### App Android
- `POST /app/request`: Inicia o processo pelo lado do App (gera QR Code/Link).
- `GET /app/status`: Verifica se o teste foi ativado.

---
**Desenvolvido para automação do ecossistema BlueTV.**
