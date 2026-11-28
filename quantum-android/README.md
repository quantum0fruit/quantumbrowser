# Quantum Browser til Android

En Android-browser med de samme ideer som computerversionen:

- Faner og inkognitofaner, adresselinje med søgning, bogmærker og historik
- Reklame- og tracker-blokering (indbygget liste med over 80.000 domæner) og Privacy Dashboard
- Fjerner sporings-parametre (utm_*, fbclid …) fra links
- AI-chat, AI-sidelæser med løbende resuméer og Dream Mode (AI kører på din egen Cloudflare-server)
- Tidszoner med besked, når telefonen skifter tidszone
- Ny fane-side med ur, søgning og genveje

## Sådan får du APK-filen (ingen installation på computeren)

Du skal bruge en gratis GitHub-konto. GitHub bygger så appen for dig i skyen.

1. Gå til github.com og log ind (eller opret en konto).
2. Tryk **New repository**. Giv det et navn, fx `quantum-android`, vælg **Public**, og tryk **Create repository**.
3. På den nye side trykker du **uploading an existing file**.
4. Pak denne zip-fil ud på din computer. Åbn den udpakkede mappe `quantum-android`, markér **alt indholdet** (alle filer og mapper, også den skjulte mappe `.github`), og træk det ind i browservinduet. Vent, til alt er uploadet, og tryk **Commit changes**.
   - Kan du ikke se `.github`: slå "Skjulte filer" til i Stifinder (Vis → Skjulte elementer).
5. Klik på fanen **Actions**. Der kører nu en opgave, der hedder "Byg Quantum Browser (APK)". Den tager 5-10 minutter. Vent, til den er grøn.
6. Hent APK'en på en af to måder:
   - Klik på **Releases** i højre side af repoet, og hent `QuantumBrowser.apk`. Det kan du gøre direkte fra telefonen.
   - Eller åbn den færdige kørsel under Actions og hent **QuantumBrowser-apk** nederst.
7. Åbn filen på telefonen. Android spørger, om du vil tillade installation fra denne kilde. Tillad det, og tryk Installer.

Skal du ændre noget senere, retter du filerne i repoet (eller uploader nye), og GitHub bygger en ny APK automatisk.

## Hvis bygningen fejler

Åbn den røde kørsel under Actions, klik på trinnet "Byg APK", og kopiér fejlteksten til Claude, så bliver den rettet.

## Serveren

AI'en bruger din Cloudflare-server `https://quantum-sync.madebykids111.workers.dev` (samme som computerversionen). Adressen står i `app/src/main/java/com/quantum/browser/Ai.java`. Kontokoden laves automatisk på telefonen og vises under Indstillinger → Om.

## Begrænsninger

- Inkognito på Android gemmer ikke historik, cache eller formulardata, men cookies deles med almindelige faner (Android WebView kan ikke adskille dem).
- Ingen VPN/proxy og ingen synkronisering af data mellem enheder i denne version.
