package code.name.monkey.retromusic.glide.artistimage

import android.content.Context
import code.name.monkey.retromusic.model.Data
import code.name.monkey.retromusic.model.DeezerResponse
import code.name.monkey.retromusic.network.DeezerService
import code.name.monkey.retromusic.util.MusicUtil
import code.name.monkey.retromusic.util.PreferenceUtil
import com.bumptech.glide.Priority
import com.bumptech.glide.integration.okhttp3.OkHttpStreamFetcher
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.data.DataFetcher
import com.bumptech.glide.load.model.GlideUrl
import okhttp3.OkHttpClient
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream


class ArtistImageFetcher(
    private val context: Context,
    private val deezerService: DeezerService,
    val model: ArtistImage,
    private val okhttp: OkHttpClient
) : DataFetcher<InputStream> {

    private var streamFetcher: OkHttpStreamFetcher? = null
    private var response: Call<DeezerResponse>? = null
    private var isCancelled: Boolean = false

    override fun getDataClass(): Class<InputStream> {
        return InputStream::class.java
    }

    override fun getDataSource(): DataSource {
        return DataSource.REMOTE
    }

    override fun loadData(priority: Priority, callback: DataFetcher.DataCallback<in InputStream>) {
        try {
            if (!MusicUtil.isArtistNameUnknown(model.artist.name) &&
                PreferenceUtil.isAllowedToDownloadMetadata(context)
            ) {
                response = deezerService.getArtistImage(model.artist.name)
                response?.enqueue(object : Callback<DeezerResponse> {
                    override fun onResponse(
                        call: Call<DeezerResponse>,
                        response: Response<DeezerResponse>
                    ) {
                        if (!response.isSuccessful) {
                            callback.onDataReady(null)
                            return
                        }

                        if (isCancelled) {
                            callback.onDataReady(null)
                            return
                        }

                        try {
                            val matches = response.body()?.data.orEmpty().filter {
                                it.name.trim().equals(model.artist.name.trim(),true)
                            }
                            val imageUrl = matches.singleOrNull()?.let { getHighestQuality(it) }.orEmpty()
                            if (imageUrl.startsWith("https://") && "/images/artist/" in imageUrl &&
                                "/images/artist//" !in imageUrl) {
                                streamFetcher = OkHttpStreamFetcher(okhttp, GlideUrl(imageUrl))
                                streamFetcher?.loadData(priority, callback)
                            } else {
                                callback.onDataReady(null)
                            }
                        } catch (e: Exception) {
                            callback.onDataReady(null)
                        }
                    }

                    override fun onFailure(call: Call<DeezerResponse>, t: Throwable) {
                        callback.onDataReady(null)
                    }
                })
            } else callback.onDataReady(null)
        } catch (e: Exception) {
            callback.onLoadFailed(e)
        }
    }

    private fun getHighestQuality(imageUrl: Data): String {
        return when {
            imageUrl.pictureXl.isNotEmpty() -> imageUrl.pictureXl
            imageUrl.pictureBig.isNotEmpty() -> imageUrl.pictureBig
            imageUrl.pictureMedium.isNotEmpty() -> imageUrl.pictureMedium
            imageUrl.pictureSmall.isNotEmpty() -> imageUrl.pictureSmall
            imageUrl.picture.isNotEmpty() -> imageUrl.picture
            else -> ""
        }
    }

    override fun cleanup() {
        streamFetcher?.cleanup()
    }

    override fun cancel() {
        isCancelled = true
        response?.cancel()
        streamFetcher?.cancel()
    }
}
