TransfAgent - transformation agent for ARON
===========================================

Binary distribution of TransfAgent, the transformation agent of ARON
(ARchive ONline). The agent takes archival descriptions and digital objects
from the source systems (ELZA, PEvA II, files on disk), transforms them into
ARON's publication format and delivers them to the ARON core. It keeps the
public portal separated from the internal information systems.


Contents of this bundle
-----------------------

  transfagent.jar                   the whole application - the agent and its
                                    administration web UI in one executable
                                    jar with an embedded web server
  config/transfagent.yml.template   annotated configuration template
  README.txt                        this file
  LICENSE.txt                       license terms

The bundle does not contain types.yaml, the configuration of the record types.
It must be identical to the one of the ARON portal the agent publishes to, so
it is taken from the portal installation (step 4 below).

The administrator documentation (in Czech) is published at
https://docs.lightcomp.cz/aron, chapter "Transformacni agent".


Requirements
------------

  * Java 11
  * PostgreSQL
  * for JPEG 2000 images the native libraries OpenJPEG and libjpeg-turbo;
    on Debian: apt install libopenjp2-7 libturbojpeg0
  * an ARON portal (ARON 1 or ARON 2) whose internal interfaces the agent
    can reach


Installation
------------

1) Create a database and a database user, and make that user its owner:

     createuser -P transfagent
     createdb -E UTF-8 --locale=cs_CZ.UTF-8 -O transfagent transfagent

   The schema itself is created and upgraded by the agent on startup.

2) Unpack this bundle into an installation directory, for example
   /opt/transfagent. The result is transfagent.jar with a config/ directory
   next to it.

3) Copy the template and edit your copy:

     cp config/transfagent.yml.template config/transfagent.yml

   At a minimum set the database connection (spring.datasource), the working
   directory (aron.workDir), the connection to the ARON core (aronCore), the
   administrator password (ui.adminPassword) and at least one data source
   (elza, peva2 or filestore). Every section is described in the template.

4) Copy types.yaml from the installation of the ARON portal to
   config/types.yaml.

5) Start the agent from the installation directory:

     java -jar transfagent.jar

   It reads config/transfagent.yml relative to the working directory, so
   start it from the installation directory.

6) Check that it is running. The agent serves the WSDL of the service the
   ARON core calls, and the administration UI (user admin):

     http://localhost:8088/ws/ApuTransformManager?wsdl
     http://localhost:8088/

   Then configure automatic startup as a service, for example a systemd unit
   /etc/systemd/system/transfagent.service:

     [Unit]
     Description=ARON Transfagent
     After=network.target postgresql.service

     [Service]
     User=transfagent
     WorkingDirectory=/opt/transfagent
     ExecStart=/usr/bin/java -jar transfagent.jar
     SuccessExitStatus=143

     [Install]
     WantedBy=multi-user.target

7) In the configuration of the ARON portal, set the address of the
   transformation agent to http://<agent host>:8088/ws/ApuTransformManager
   (ARON 2: transformation-agent-url).


Network
-------

The SOAP interface /ws/* on port 8088 is called by the ARON core and needs no
login. Keep the port on an internal network; never publish it to the internet
through a reverse proxy. The same applies to the internal interfaces of the
portal the agent calls (/cxf/* of the ARON core).


Upgrading
---------

Back up the database, stop the service, replace transfagent.jar with the one
from the new bundle and start the service again. The database schema is
upgraded on startup. Unpacking the new bundle over the installation directory
replaces only transfagent.jar, the template, README.txt and LICENSE.txt:
config/transfagent.yml and config/types.yaml are not part of the bundle and
stay as they are. Compare the new config/transfagent.yml.template with your
configuration for new options.
