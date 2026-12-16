# HANDOFF — task/main/incremental-build

Branch/worktree creato da `main` di DSpace (`7f14f4792e6`) per sperimentare:

1. compilazione incrementale **class-level** con `cmunier/incremental-compiler-maven-extension`
2. esecuzione e hot-reload di `server-boot` tramite `spring-boot-maven-plugin` + `spring-boot-devtools`

> Stato: **sperimentale**. Non mergiare in main senza risolvere i problemi elencati sotto.

## Modifiche incluse in questo branch

- `.mvn/extensions.xml`: abilita
  `eu.munier.maven.extensions:incremental-compiler-maven-extension:1.0.0-SNAPSHOT`
  (richiede il jar in `~/.m2/repository`, vedi sotto).
- `pom.xml` (radice): `maven-compiler-plugin` senza ErrorProne/fork.
  ErrorProne usava `fork=true` + argomenti `-J--add-exports...`, incompatibili con il
  compilatore in-process dell'estensione (`error: invalid flag: -J...`).
  Restano solo `-Xpkginfo:always` e `-parameters`.
- `dspace/modules/server-boot/pom.xml`:
  - dipendenza `spring-boot-devtools` (`runtime`, `optional`);
  - `spring-boot-maven-plugin` con `mainClass=org.dspace.app.ServerBootApplication`.

## Prerequisiti / configurazione globale (fuori dal repo)

- Maven 3.10.3 (o mvnd 1.0.6 con Maven 3.9.16).
- `~/.mavenrc`:
  `MAVEN_ARGS="-Dmaven.repo.local.tail=$HOME/.m2/shared -Daether.syncContext.named.factory=file-lock"`
  e `MAVEN_OPTS="-Xms512m -Xmx2g -XX:+UseG1GC"`.
- `~/.m2/shared`: repository sola lettura con i rilasci (spostati da `~/.m2/repository`
  con `rsync --remove-source-files --exclude='*-SNAPSHOT*'`); la locale contiene gli SNAPSHOT.
- `~/.local/bin/mvnd`: wrapper che inietta
  `-Dmaven.repo.local.tail=$HOME/.m2/shared -Daether.syncContext.named.factory=file-lock`
  (mvnd 1.0.6 non legge `~/.mavenrc` né `MAVEN_ARGS`).
- `~/.m2/mvnd.properties`: `mvnd.maxHeapSize=2G`, `threads=4`, `idleTimeout=30 minutes`,
  `jvmArgs=-XX:+UseG1GC -XX:MaxMetaspaceSize=512m`.
- Estensione installata in locale:
  ```bash
  git clone https://github.com/cmunier/incremental-compiler-maven-extension /tmp/inc-ext
  cd /tmp/inc-ext && git rev-parse HEAD   # revisione verificata: ad10eb4
  mvn -q -DskipTests install
  ```
  Revisione sicurezza statica: nessun codice di rete/esecuzione sospetto, dipendenze
  ASM/SLF4J/Maven core; repo molto giovane (1★, 1 contributor, nessuna release).

## Comandi utili

```bash
# compilazione incrementale (solo moduli toccati)
mvnd -o -pl :dspace-api -am compile -DskipTests
mvnd -o -pl :dspace-api compile        # se i moduli dipendenti sono gia' installati

# build completa necessaria per spring-boot:run (installa anche i SNAPSHOT in ~/.m2)
mvnd -pl :server-boot -am install -DskipTests

# avvio Spring Boot (dspace.dir valido, PostgreSQL/Solr attivi)
cd dspace/modules/server-boot
mvnd -o spring-boot:run \
  -Dspring-boot.run.arguments="--dspace.dir=/path/al/dspace-dir --logging.config=/path/al/dspace-dir/config/log4j2.xml"
```

## Risultati dei test

### Compilazione incrementale (OK)
- 1a build `dspace-services`/`dspace-api`: full.
- build senza modifiche: 0 ricompilati (dopo la 1a build di stabilizzazione: la prima
  esecuzione puo' ricompilare classi per stato iniziale).
- commento o metodo `private` aggiunto in `Harvest.java`: 1/2205 classi ricompilate in
  `dspace-api`; `dspace-oai` up-to-date.
- metodo `public` aggiunto: 2/2205 in 2 round; `dspace-oai` up-to-date (nessun riferimento).

### Esecuzione Spring Boot + ambiente docker temporaneo (OK)
- Postgres 16 nuovo + Solr temporaneo (immagine `dspace/dspace-solr`, configset
  `dedup`/`ocr` dal repo) con core vuoti.
- DB inizializzato da zero con `./bin/dspace database migrate`.
- Config usata: `dspace/config` del worktree + `local.cfg` con `dspace.dir`, `db.url`,
  `solr.server` del test.
- `mvnd -o spring-boot:run ...`: app avviata in ~35–45 s, Tomcat su `/server`,
  `/server/api` risponde 200, LiveReload su 35729.
- Nota: `actuator/health` risultava `DOWN` per errori S3 assetstore della config copiata
  (headBucket), non bloccante per `/server/api`.

## Problemi aperti

1. **ErrorProne disattivato**: incompatibilita' con il compilatore in-process
   dell'estensione (`-J` argv). Da risolvere se si vuole tenere ErrorProne in CI.
2. **DevTools restart fallisce su DSpace**: alla modifica di una classe in
   `server-boot`, DevTools rileva il cambio e tenta il restart, ma va in
   `BindException: Indirizzo già in uso` sulla porta 8080 (il vecchio Tomcat non
   rilascia la porta). Serve un fix del lifecycle/contesto DSpace o workaround.
3. **`dspace-api` non entra nel live-reload**:
   - `spring-boot:run` vede `dspace-api` come jar da `~/.m2`, quindi modifiche a
     `dspace-api/target/classes` non vengono viste;
   - il parametro corretto del plugin (3.5.16) e' `additionalClasspathElements`
     (NON `<folders>`, che viene ignorato), ma aggiungendo `dspace-api/target/classes`
     e `dspace-services/target/classes` l'avvio fallisce con
     `BeanNotOfRequiredTypeException: ... ConfigurationService ... was actually
     DSpaceConfigurationService` (conflitto di classloader tra DevTools e kernel DSpace);
   - aggiungere anche `dspace-server-webapp/target/classes` e `dspace/config` peggiora
     la situazione (errori AOP/duplicati). La configurazione XML va letta da
     `dspace.dir/config`, non messa sul classpath.
4. **Estensione sperimentale**: SNAPSHOT, Maven 3.8/3.9 dichiarati (testata con 3.9.16
   via mvnd, non con 3.10.3), un solo autore, nessuna release. Testare in CI/prima di
   adottarla.
5. **`mvn install` necessario per `spring-boot:run`**: accumula SNAPSHOT in `~/.m2`
   (gestiti da `~/dev/scripts/disk-cleanup/clean-maven-builds.sh`).

## Prossimi passi suggeriti

- Investigare il `BindException` al restart DevTools (chiusura Tomcat/contesto DSpace)
  prima di considerare l'hot reload utilizzabile.
- Provare `spring.devtools.restart.quiet-period`/`poll-interval` (poll > quiet) per
  escludere race sull'evento di cancellazione/creazione classe dell'estensione.
- Se serve hot-reload di `dspace-api`, valutare JRebel/HotswapAgent oppure un
  classloader dedicato; `additionalClasspathElements` da solo non basta.
- Confrontare con Takari Lifecycle 2.4.0 (alternativa matura, patch in
  `dspace/.idea/shelf/takari-dsapce/shelved.patch`, richiede Maven 3.9.13+).
- Ripristinare ErrorProne (es. profilo separato/CI) quando si esce dallo stato
  sperimentale.

## Pulizia ambiente di test

Container temporanei (`dspace-it-db`, `dspace-it-solr`), worktree di prova e
`/tmp/opencode/dspace-it-dir` sono stati rimossi. Restano in `~/.m2/repository` gli
SNAPSHOT installati dalla build di prova e il clone dell'estensione in `/tmp/inc-ext`.
