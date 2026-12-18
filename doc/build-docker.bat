@echo off
rem Build the documentation locally (doc\build\html) in the Sphinx image the CI
rem uses; it carries sphinx_rtd_theme and plantuml for the diagrams.

docker pull gitlab-registry.lightcomp.cz/lightcomp/docker-images/sphinxdoc7:latest

docker run --rm -v "%cd%:/data" -w /data --name transfagent-doc gitlab-registry.lightcomp.cz/lightcomp/docker-images/sphinxdoc7:latest make html
