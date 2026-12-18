.. _ta_install:

=======================
Instalace
=======================

Požadavky
=============

 * Operační systém: Linux nebo Windows
 * Java 11
 * Databáze PostgreSQL
 * Pro obrazy JPEG 2000 nativní knihovny OpenJPEG a libjpeg-turbo,
   v Debianu: ``apt install libopenjp2-7 libturbojpeg0``
 * Portál ARON (ARON 1 nebo ARON 2), jehož interní rozhraní jsou
   z agenta dostupná

Pro transformačního agenta je vhodné vytvořit
samostatný databázový účet a samostatný systémový
účet pro jeho spuštění. V dokumentaci se dále
předpokládá použití databázového i systémového
účtu **transfagent**.

Dále je popsána instalace jako služba systemd. Další možnosti
(služba systému Windows, init.d) popisuje
`dokumentace Spring Boot <https://docs.spring.io/spring-boot/docs/2.3.x/reference/html/deployment.html#deployment-install>`_.


Instalační balíček
==================

Agent se instaluje z instalačního balíčku :file:`transfagent-<verze>.zip`.
Balíček obsahuje:

 * :file:`transfagent.jar` - celá aplikace, tj. agent i jeho administrační
   webové rozhraní v jednom spustitelném souboru se zabudovaným webovým
   serverem
 * :file:`config/transfagent.yml.template` - vzorová konfigurace s popisem
   všech sekcí
 * :file:`csc-metrics.json` - profil metrik pro monitorování v CSC
   (viz :ref:`ta_monitoring`)
 * :file:`doc/` - tato dokumentace
 * :file:`README.txt`, :file:`LICENSE.txt`

Balíček neobsahuje :file:`types.yaml`, konfiguraci typů záznamů. Ta musí
být shodná s konfigurací portálu ARON, do kterého agent publikuje, proto
se přebírá z instalace portálu (viz :ref:`ta_install_config`).

Balíček se rozbalí do instalačního adresáře, obvykle :file:`/opt/transfagent`:

::

  mkdir -p /opt/transfagent
  unzip transfagent-<verze>.zip -d /opt/transfagent
  chown -R transfagent:transfagent /opt/transfagent


.. _ta_install_db:

Vytvoření databáze
=====================

Databáze se vytváří pro data v kódování UTF-8
s českým řazením.

Příklad (vlastníkem bude uživatel **transfagent**):

::

  createuser -P transfagent
  createdb -E UTF-8 --locale=cs_CZ.UTF-8 -T template0 -O transfagent transfagent

Šablona ``template0`` je nutná: výchozí šablona ``template1`` má obvykle
locale serveru a PostgreSQL z ní databázi s jiným řazením nevytvoří.

Databázové schéma vytváří a aktualizuje agent sám při spuštění.

.. _ta_install_config:

Vytvoření a úprava konfigurace
=================================

::

  cd /opt/transfagent
  cp config/transfagent.yml.template config/transfagent.yml
  cp <instalace portálu ARON>/types.yaml config/types.yaml

Následně se konfigurace upraví (viz :ref:`ta_ta_config`). Nastavit je
potřeba alespoň připojení k databázi (``spring.datasource``), pracovní
adresář (``aron.workDir``), připojení k jádru ARON (``aronCore``), heslo
administrátora (``ui.adminPassword``) a alespoň jeden zdroj dat
(``elza``, ``peva2`` nebo ``filestore``).

Uživatel ``admin`` s heslem ``ui.adminPassword`` se založí při prvním
spuštění; pozdější změna hesla v konfiguraci se už neprojeví a vyžaduje
úpravu v databázi.

Agent čte :file:`config/transfagent.yml` relativně k pracovnímu adresáři,
spouští se proto z instalačního adresáře:

::

  cd /opt/transfagent
  java -jar transfagent.jar

Agent poskytuje WSDL rozhraní, které volá jádro ARON, a administrační
webové rozhraní (uživatel ``admin``). Jejich dostupnost ověří:

 * ``http://localhost:8088/ws/ApuTransformManager?wsdl``
 * ``http://localhost:8088/``

.. _ta_install_svc:

Příprava služby (systemd)
---------------------------

Přidání souboru služby :file:`/etc/systemd/system/transfagent.service`.

Definice služby:

::

  [Unit]
  Description=ARON Transformační agent
  After=network.target postgresql.service

  [Service]
  User=transfagent
  WorkingDirectory=/opt/transfagent
  ExecStart=/usr/bin/java -jar transfagent.jar
  SuccessExitStatus=143

  [Install]
  WantedBy=multi-user.target


Povolení a spuštění služby:

::

  systemctl enable --now transfagent.service


Napojení portálu ARON
=====================

V konfiguraci portálu ARON se nastaví adresa transformačního agenta
``http://<server agenta>:8088/ws/ApuTransformManager``
(ARON 2: ``transformation-agent-url``), viz :ref:`api_transform_agent`.


Síť
===

Rozhraní SOAP :file:`/ws/*` na portu 8088 volá jádro ARON a nevyžaduje
přihlášení. Port musí zůstat ve vnitřní síti; nikdy se nezveřejňuje do
internetu přes reverzní proxy. Totéž platí pro interní rozhraní portálu,
která volá agent (:file:`/cxf/*` jádra ARON).


Aktualizace
===========

Zálohujte databázi, zastavte službu, nahraďte :file:`transfagent.jar`
souborem z nového balíčku a službu znovu spusťte. Schéma databáze se
aktualizuje při spuštění.

Rozbalení nového balíčku přes instalační adresář (``unzip -o``) nahradí
jen :file:`transfagent.jar`, vzorovou konfiguraci, :file:`csc-metrics.json`,
:file:`doc/`, :file:`README.txt` a :file:`LICENSE.txt`. Soubory
:file:`config/transfagent.yml` a :file:`config/types.yaml` nejsou součástí
balíčku a zůstanou zachovány. Novou vzorovou konfiguraci porovnejte
s vlastní kvůli novým volbám.
