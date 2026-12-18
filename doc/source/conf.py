# Sphinx configuration of the TransfAgent documentation (in Czech).
#
# Build: "make html" in doc/ (needs Sphinx, sphinx_rtd_theme and
# sphinxcontrib-plantuml with the plantuml command). build-docker.bat runs the
# build in the image the CI uses. Output: doc/build/html, which the release
# bundle ships as doc/.

project = 'TransfAgent'
copyright = '2020-2026, LightComp v.o.s.'
author = 'LightComp v.o.s.'

extensions = [
    'sphinx.ext.todo',
    'sphinxcontrib.plantuml',
]

language = 'cs'
todo_include_todos = True

html_theme = 'sphinx_rtd_theme'
html_static_path = ['_static']
html_css_files = [
    'css/custom.css',
]

plantuml_output_format = 'svg'
plantuml_latex_output_format = 'pdf'

# PDF (make latexpdf), the same setup as the ARON documentation.
latex_engine = 'xelatex'
latex_elements = {
    'papersize': 'a4paper',
    'pointsize': '11pt',
    'preamble': r'''\usepackage{longtable}''',
    'fontpkg': r'''\setmainfont{FreeSerif}[
  UprightFont    = *,
  ItalicFont     = *Italic,
  BoldFont       = *Bold,
  BoldItalicFont = *BoldItalic
]
\setsansfont{FreeSans}[
  UprightFont    = *,
  ItalicFont     = *Oblique,
  BoldFont       = *Bold,
  BoldItalicFont = *BoldOblique,
]
\setmonofont{FreeMono}[
  UprightFont    = *,
  ItalicFont     = *Oblique,
  BoldFont       = *Bold,
  BoldItalicFont = *BoldOblique,
]
''',
    'printindex': '',
}
latex_documents = [
    ('index', 'transfagent.tex', 'TransfAgent - příručka', 'LightComp v.o.s.', 'manual'),
]
latex_show_urls = 'footnote'
latex_use_latex_multicolumn = True
latex_domain_indices = False
