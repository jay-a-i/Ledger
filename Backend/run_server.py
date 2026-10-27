import uvicorn
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from api.api import api_router
from config import CORS_ORIGINS

app = FastAPI(
    title="Ledger API",
    version="1.0.0",
    description="Personal business ledger API. Register or log in to get a bearer token.",
)
app.include_router(api_router, prefix="/api/v1")
app.add_middleware(
    CORSMiddleware,
    allow_origins=CORS_ORIGINS,
    allow_credentials=True,
    allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
    allow_headers=["Authorization", "Content-Type"],
)


@app.get("/", tags=["Health"], summary="Service metadata")
async def root():
    return {"project": "Ledger", "docs": "/docs"}


if __name__ == "__main__":
    uvicorn.run("run_server:app", host="127.0.0.1", port=8000, reload=True)
