# EcoTrack

App Android para registar ações ecológicas do dia a dia (andar a pé, prato vegetariano, duche curto, reciclar, poupar energia) e ver quanto CO2 e água se poupou. Projeto de Programação de Dispositivos Móveis (UBI).

## Funcionalidades

- **Início**: streak diário, nível e XP, impacto de hoje e ações recentes.
- **Registar**: 16 ações em 5 categorias (Transporte, Alimentação, Água, Reciclagem, Energia), com estimativa do impacto antes de guardar.
- **Impacto**: gráfico semanal e equivalências ("≈ 20 dias de água para beber").
- **Histórico** e **Detalhe**: lista por dia, editar e apagar ações.
- **Conquistas**: medalhas por objetivos.
- **Comunidade**: ranking semanal global e de amigos (código de amigo de 6 caracteres).
- **Descobrir**: qualidade do ar e meteorologia da zona (Open-Meteo, sem chave).
- **Sensores**: passos (contador de passos do telemóvel), localização e fotos de ações.
- **Perfil**: foto de perfil, lembretes diários, exportar CSV, alterar password e eliminar conta.

Funciona offline: os dados ficam em Room e sincronizam com o Firestore quando há rede.

## Requisitos

- Android Studio recente, JDK 11 ou superior.
- Dispositivo ou emulador com Android 10 (API 29) ou superior.

## Compilar e correr

```powershell
./gradlew.bat :app:assembleDebug
```

Ou abrir a pasta no Android Studio e carregar em Run.

Testes (JVM, com Robolectric):

```powershell
./gradlew.bat :app:testDebugUnitTest
```

## Firebase

A cloud é Firebase Authentication (email e password) e Cloud Firestore, no plano gratuito (sem Storage nem Cloud Functions).

- Com `app/google-services.json` a app usa o projeto Firebase real. O ficheiro do repositório aponta para o projeto do autor.
- Sem esse ficheiro a app compila na mesma e corre em **modo de demonstração**: contas, sincronização e ranking são simulados no próprio dispositivo. Os testes correm sempre neste modo.

Para usar outro projeto Firebase:

1. Criar o projeto na consola do Firebase e adicionar uma app Android com o pacote `pt.ubi.di.pdm.ecotrack`.
2. Ativar Authentication › Email/Password e criar a base de dados Firestore.
3. Substituir `app/google-services.json` pelo ficheiro descarregado.
4. Publicar as regras de [`firestore.rules`](firestore.rules) em Firestore › Regras.

## Permissões

| Permissão | Para quê |
|---|---|
| Internet | Firebase e Open-Meteo |
| Localização | Descobrir (qualidade do ar da zona) e Sensores |
| Reconhecimento de atividade | Contador de passos |
| Notificações | Lembretes diários |

## Estrutura

```
app/src/main/java/pt/ubi/di/pdm/ecotrack/
  auth/        contas (Firebase ou simuladas)
  community/   ranking e amigos
  data/        Room e sincronização com o Firestore
  discover/    Open-Meteo com cache
  domain/      modelos, fatores de impacto, níveis e medalhas
  reminders/   lembretes com WorkManager
  ui/          um pacote por ecrã (Fragment + ViewModel)
```

Stack: Kotlin, ViewBinding, Navigation, Room, WorkManager, Material 3, Firebase.

## Limitações conhecidas

- Os fatores de CO2 e água por ação são estimativas a partir de valores típicos, não valores oficiais (ver `domain/Models.kt`).
- O ranking é calculado no cliente, por isso uma app alterada pode enviar valores falsos.
- Os lembretes podem chegar alguns minutos atrasados (o WorkManager não garante a hora exata).
