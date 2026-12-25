# SiriusAI

The backend runs `worker.py` on the local CPU and communicates over standard input and output. The weights are distributed separately. See the [setup instructions](../../README.md#модель-siriusai-и-рекомендации), [model notice](NOTICE.txt) and [Apache 2.0 license](LICENSE-APACHE-2.0.txt).

After installing the dependencies in `backend/.venv` and placing `best.safetensors` in `backend/ai/model`, run these commands from `backend/ai` on Windows.

```powershell
..\.venv\Scripts\python.exe -m sirius.predict "астрономия"
..\.venv\Scripts\python.exe check_profiles.py
```

On Linux use `../.venv/bin/python`. For an external model directory use `--directory` with `sirius.predict`. The worker and `check_profiles.py` also support `SIRIUS_AI_MODEL_DIR`.
