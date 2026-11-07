Reference cases for `WordPiece`. `cases.tsv` holds base64 text and the ids that Hugging Face
`tokenizers` 0.23.3 produced for it, using `vocab.txt` with the same normalizer and pre-tokenizer
as potion-base-8M (BertNormalizer lowercase, accents stripped; BertPreTokenizer; WordPiece "##").
